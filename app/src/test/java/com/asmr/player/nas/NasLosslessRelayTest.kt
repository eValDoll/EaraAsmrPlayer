package com.asmr.player.nas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.asmr.player.LocalizedRobolectricTest
import com.asmr.player.data.local.db.AppDatabase
import com.asmr.player.data.remote.download.DownloadArchiveFiles
import com.asmr.player.data.remote.download.DownloadStorageEntry
import com.asmr.player.data.remote.download.DownloadStorageGateway
import com.asmr.player.data.remote.download.nasLosslessContentsMatch
import com.asmr.player.data.remote.download.publishDlsiteLosslessArchive
import com.asmr.player.data.remote.download.readNasDownloadSubtitles
import com.asmr.player.data.remote.download.upsertDownloadedAlbumToLibrary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.util.ReflectionHelpers
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class NasLosslessRelayTest : LocalizedRobolectricTest() {
    @Test
    fun finalImportListsEachDirectoryOnceAndReadsArchivedSubtitlesLocally() = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("library_workspace", Context.MODE_PRIVATE)
        val previousClient = ReflectionHelpers.getStaticField<WebDavClient?>(ActiveWebDav::class.java, "cached")
        val subtitleBytes = "WEBVTT\n\n00:00:00.000 --> 00:00:01.000\n字幕内容".encodeToByteArray()
        val stage = File.createTempFile("eara-dlsite-import-", ".zip", context.cacheDir)
        val contents = mapOf("audio/track.wav" to byteArrayOf(1, 2, 3), "lyrics/track.vtt" to subtitleBytes)
        ZipOutputStream(stage.outputStream()).use { zip ->
            for ((path, bytes) in contents) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }

        MockWebServer().use { server ->
            ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", null)
            preferences.edit().putBoolean("nas", true).putString("address", server.url("/music/").toString()).commit()
            LibraryWorkspace.initialize(context)
            val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            try {
                val folder = "/music/.eara-downloads/RJ123456"
                val root = LibraryWorkspace.tree(".eara-downloads/RJ123456").toString()
                val childrenStarted = CountDownLatch(2)
                fun entry(path: String, size: Int? = null) = """
                    <D:response><D:href>$path</D:href><D:propstat><D:prop>
                    <D:resourcetype>${if (size == null) "<D:collection/>" else ""}</D:resourcetype>
                    <D:getcontentlength>${size ?: 0}</D:getcontentlength>
                    </D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
                """.trimIndent()
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if (request.method == "PUT" && request.path == "$folder/.download_complete") {
                            return MockResponse().setResponseCode(201)
                        }
                        if (request.method != "PROPFIND" || request.getHeader("Depth") != "1") {
                            return MockResponse().setResponseCode(500)
                        }
                        val result = when (val path = request.path) {
                            "$folder/" -> entry(path) + entry("${path}audio/") + entry("${path}lyrics/") +
                                entry("${path}notes.txt", 42)
                            "$folder/audio/", "$folder/lyrics/" -> {
                                childrenStarted.countDown()
                                if (!childrenStarted.await(5, TimeUnit.SECONDS)) return MockResponse().setResponseCode(500)
                                val file = contents.entries.single { (name, _) -> "$folder/$name".startsWith(path) }
                                entry(path) + entry("$folder/${file.key}", file.value.size)
                            }
                            else -> return MockResponse().setResponseCode(500)
                        }
                        return MockResponse().setResponseCode(207)
                            .setBody("""<D:multistatus xmlns:D="DAV:">$result</D:multistatus>""")
                    }
                }
                val storage = DownloadStorageGateway(context)
                val snapshot = storage.walkNasDownload(root)
                assertTrue(nasLosslessContentsMatch(stage, snapshot))
                val subtitles = readNasDownloadSubtitles(snapshot, { error("Unexpected subtitle GET") }, stage)
                val cover = checkNotNull(upsertDownloadedAlbumToLibrary(
                    db = database, appContext = context, rootDir = root,
                    taskTitle = "RJ123456", taskSubtitle = "",
                    documentEntries = snapshot, documentSubtitles = subtitles,
                ))
                val track = database.trackDao().getTracksForAlbumOnce(cover.albumId).single()
                assertEquals("字幕内容", database.trackDao().getSubtitlesForTrack(track.id).single().text)
                val index = checkNotNull(database.localTreeCacheDao().webDavFiles(cover.albumId, root))
                assertEquals(setOf("audio/track.wav", "lyrics/track.vtt", "notes.txt"), index.map { it.relativePath }.toSet())
                storage.markNasDownloadComplete(root)

                assertEquals(4, server.requestCount)
                val requests = List(4) { server.takeRequest(1, TimeUnit.SECONDS)!! }
                assertEquals(setOf("$folder/", "$folder/audio/", "$folder/lyrics/"), requests.take(3).map { it.path }.toSet())
                assertEquals("PUT", requests.last().method)
                assertEquals("*", requests.last().getHeader("If-None-Match"))
            } finally {
                database.close()
                ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", previousClient)
                preferences.edit().clear().commit()
                LibraryWorkspace.initialize(context)
                stage.delete()
            }
        }
    }

    @Test
    fun streamsOnlyMissingExtractedFilesAndVerifiesPublicationWithoutUploadingTheZip() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("library_workspace", Context.MODE_PRIVATE)
        val previousClient = ReflectionHelpers.getStaticField<WebDavClient?>(ActiveWebDav::class.java, "cached")
        val stage = File.createTempFile("eara-dlsite-", ".zip", context.cacheDir)
        val finishedBytes = "data".encodeToByteArray()
        val missingBytes = "未送信の音声".encodeToByteArray()
        val finishedName = "done.wav"
        val missingName = "音声.wav"
        ZipOutputStream(stage.outputStream()).use { zip ->
            for ((name, bytes) in listOf(finishedName to finishedBytes, missingName to missingBytes)) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        MockWebServer().use { server ->
            ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", null)
            preferences.edit().putBoolean("nas", true)
                .putString("address", server.url("/music/").toString()).commit()
            LibraryWorkspace.initialize(context)
            try {
                val folder = "/music/.eara-downloads/RJ123456"
                val root = LibraryWorkspace.tree(".eara-downloads/RJ123456").toString()
                server.enqueue(MockResponse().setResponseCode(207).setBody("""
                    <D:multistatus xmlns:D="DAV:">
                        <D:response><D:href>$folder/</D:href><D:propstat><D:prop>
                        <D:resourcetype><D:collection/></D:resourcetype>
                        </D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
                        <D:response><D:href>$folder/$finishedName</D:href><D:propstat><D:prop>
                        <D:resourcetype/><D:getcontentlength>${finishedBytes.size}</D:getcontentlength>
                        </D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
                    </D:multistatus>
                """.trimIndent()))
                server.enqueue(MockResponse().setBody(finishedBytes.decodeToString()))
                server.enqueue(MockResponse().setResponseCode(201))

                publishDlsiteLosslessArchive(context, 1L, stage, root, "archive", DownloadStorageGateway(context))

                assertEquals(3, server.requestCount)
                val requests = List(3) { server.takeRequest() }
                assertEquals(listOf("PROPFIND", "GET", "PUT"), requests.map { it.method })
                assertEquals("$folder/$finishedName", requests[1].path)
                assertEquals("$folder/%E9%9F%B3%E5%A3%B0.wav", requests[2].path)
                assertArrayEquals(missingBytes, requests[2].body.readByteArray())
                assertTrue(stage.isFile)
                val archive = checkNotNull(DownloadArchiveFiles.observe(context, 1L).first())
                assertEquals(listOf(finishedName, missingName), archive.entries.map { it.relativePath })
                assertTrue(archive.isComplete(0))
                assertTrue(archive.isComplete(1))

                fun remote(name: String, size: Int) = DownloadStorageEntry(
                    reference = "$root/$name", relativePath = name, displayName = name,
                    mimeType = "audio/wav", sizeBytes = size.toLong(), isDirectory = false,
                )
                val prior = remote(finishedName, finishedBytes.size)
                assertFalse(nasLosslessContentsMatch(stage, listOf(prior)))
                assertTrue(nasLosslessContentsMatch(stage, listOf(prior, remote(missingName, missingBytes.size))))
            } finally {
                DownloadArchiveFiles.clear(context, 1L)
                ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", previousClient)
                preferences.edit().clear().commit()
                LibraryWorkspace.initialize(context)
                stage.delete()
            }
        }
    }
}
