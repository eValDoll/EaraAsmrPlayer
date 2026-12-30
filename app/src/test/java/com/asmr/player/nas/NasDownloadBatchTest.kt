package com.asmr.player.nas

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.asmr.player.LocalizedRobolectricTest
import com.asmr.player.data.local.db.AppDatabase
import com.asmr.player.data.local.db.AppDatabaseProvider
import com.asmr.player.data.local.db.entities.AlbumEntity
import com.asmr.player.data.remote.download.DownloadBatchRequest
import com.asmr.player.data.remote.download.DownloadDestinationStore
import com.asmr.player.data.remote.download.DownloadDirectoryCoordinator
import com.asmr.player.data.remote.download.DownloadManager
import com.asmr.player.data.remote.download.DownloadStorageGateway
import com.asmr.player.data.remote.download.EnqueueDownloadBatchResult
import com.asmr.player.data.remote.download.RelativeDownloadItem
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.util.ReflectionHelpers

class NasDownloadBatchTest : LocalizedRobolectricTest() {
    @Test
    fun looksUpOnlyRequestedFoldersAndListsAnAlbumOnceForHundredsOfFiles() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("library_workspace", Context.MODE_PRIVATE)
        val previousClient = ReflectionHelpers.getStaticField<WebDavClient?>(ActiveWebDav::class.java, "cached")
        MockWebServer().use { server ->
            ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", null)
            preferences.edit().putBoolean("nas", true)
                .putString("address", server.url("/music/").toString()).commit()
            LibraryWorkspace.initialize(context)
            val workspace = "/music/.eara-downloads"
            val album = "$workspace/RJ123456"
            val names = (1..250).map { "audio-$it.wav" }.toSet()
            fun entry(path: String, directory: Boolean = false) = """
                <D:response><D:href>$path</D:href><D:propstat><D:prop>
                <D:resourcetype>${if (directory) "<D:collection/>" else ""}</D:resourcetype>
                <D:getcontentlength>32</D:getcontentlength>
                </D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>
            """.trimIndent()
            fun reply(entries: String) = server.enqueue(MockResponse().setResponseCode(207)
                .setBody("""<D:multistatus xmlns:D="DAV:">$entries</D:multistatus>"""))

            try {
                reply(entry("$album/", true) + names.joinToString("") { entry("$album/$it") } +
                    (1..1250).joinToString("") { entry("$album/other-$it.wav") })
                val gateway = DownloadStorageGateway(context)
                val folders = gateway.batchFolders(
                    LibraryWorkspace.tree(LibraryWorkspace.DOWNLOADS).toString(), mapOf("RJ123456" to names),
                )
                val directory = folders.resolve("RJ123456")
                val files = folders.existingFiles(directory, names)
                assertEquals(names, files.keys)
                assertTrue(files.values.all { it.size == 32L })
                assertEquals(directory, folders.resolve("RJ123456"))
                assertEquals(1, server.requestCount)
                val listing = server.takeRequest()
                assertEquals("$album/", listing.path)
                assertEquals("1", listing.getHeader("Depth"))

                server.enqueue(MockResponse().setResponseCode(404))
                gateway.deleteNasDownloadDirectory(directory)
                val deleted = server.takeRequest()
                assertEquals("DELETE", deleted.method)
                assertEquals("$album/", deleted.path)

                server.enqueue(MockResponse().setResponseCode(404))
                reply(entry("$workspace/", true))
                server.enqueue(MockResponse().setResponseCode(201))
                val fresh = gateway.batchFolders(
                    LibraryWorkspace.tree(LibraryWorkspace.DOWNLOADS).toString(), mapOf("RJ654321" to names),
                )
                val freshDirectory = fresh.resolve("RJ654321")
                assertTrue(fresh.existingFiles(freshDirectory, names).isEmpty())
                val creation = List(3) { server.takeRequest() }
                assertEquals(listOf("$workspace/RJ654321/", "$workspace/", "$workspace/RJ654321"), creation.map { it.path })
                assertEquals(listOf("PROPFIND", "PROPFIND", "MKCOL"), creation.map { it.method })
            } finally {
                ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", previousClient)
                preferences.edit().clear().commit()
                LibraryWorkspace.initialize(context)
            }
        }

    }

    @Test
    fun largeDatabaseIndexUsesExactLiveFileChecksForSmallSelection() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = context.getSharedPreferences("library_workspace", Context.MODE_PRIVATE)
        val previousClient = ReflectionHelpers.getStaticField<WebDavClient?>(ActiveWebDav::class.java, "cached")
        MockWebServer().use { server ->
            ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", null)
            preferences.edit().putBoolean("nas", true)
                .putString("address", server.url("/music/").toString()).commit()
            LibraryWorkspace.initialize(context)
            val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            val schedulerDatabase = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
            val previousDatabase = ReflectionHelpers.getStaticField<AppDatabase?>(AppDatabaseProvider::class.java, "instance")
            ReflectionHelpers.setStaticField(AppDatabaseProvider::class.java, "instance", schedulerDatabase)
            try {
                val storage = DownloadStorageGateway(context)
                val root = LibraryWorkspace.tree(LibraryWorkspace.DOWNLOADS).toString()
                val albumRoot = storage.nasBatchChildReference(root, "RJ123456")
                val albumId = database.albumDao().upsertImportedAlbum(
                    AlbumEntity(title = "RJ123456", rjCode = "RJ123456", path = albumRoot, downloadPath = albumRoot),
                )
                val files = (1..1_500).map { number ->
                    val name = "track-$number.wav"
                    WebDavFile(name, storage.nasChildReference(albumRoot, name), 32)
                }
                database.localTreeCacheDao().storeWebDavFiles(albumId, albumRoot, files)
                assertTrue(database.localTreeCacheDao().hasLargeWebDavIndex(albumId, albumRoot))

                val path = "/music/.eara-downloads/RJ123456"
                server.dispatcher = object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        if (request.getHeader("Depth") != "0") return MockResponse().setResponseCode(500)
                        return when (request.path) {
                            "$path/track-1.wav" -> MockResponse().setResponseCode(207).setBody("""
                                <D:multistatus xmlns:D="DAV:"><D:response><D:href>$path/track-1.wav</D:href>
                                <D:propstat><D:prop><D:resourcetype/><D:getcontentlength>64</D:getcontentlength>
                                </D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>
                            """.trimIndent())
                            "$path/track-2.wav" -> MockResponse().setResponseCode(404)
                            else -> MockResponse().setResponseCode(500)
                        }
                    }
                }
                val coordinator = DownloadDirectoryCoordinator(database, DownloadDestinationStore(context), storage)
                val manager = DownloadManager(context, database, coordinator, storage)
                val result = manager.enqueueBatch(DownloadBatchRequest(
                    albumDirectoryName = "RJ123456",
                    logicalTaskKey = "album:RJ123456",
                    items = listOf("track-1.wav", "track-2.wav").map { name ->
                        RelativeDownloadItem("https://example.test/$name", name)
                    },
                ))
                assertEquals(EnqueueDownloadBatchResult.Accepted(2), result)
                assertEquals(2, server.requestCount)
                val dao = database.downloadDao()
                val items = dao.getItemsForTask(dao.getAllTasksOnce().single().id).associateBy { it.fileName }
                assertEquals(64L, items.getValue("track-1.wav").total)
                assertEquals("FINALIZING", items.getValue("track-1.wav").state)
                assertEquals("QUEUED", items.getValue("track-2.wav").state)
            } finally {
                ReflectionHelpers.setStaticField(AppDatabaseProvider::class.java, "instance", previousDatabase)
                schedulerDatabase.close()
                database.close()
                ReflectionHelpers.setStaticField(ActiveWebDav::class.java, "cached", previousClient)
                preferences.edit().clear().commit()
                LibraryWorkspace.initialize(context)
            }
        }
    }
}
