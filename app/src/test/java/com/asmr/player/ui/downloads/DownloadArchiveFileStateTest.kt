package com.asmr.player.ui.downloads

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.asmr.player.LocalizedRobolectricTest
import com.asmr.player.data.remote.download.DownloadArchiveEntry
import com.asmr.player.data.remote.download.DownloadArchiveFiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class DownloadArchiveFileStateTest : LocalizedRobolectricTest() {
    @Test
    fun reloadingArchiveKeepsItsFoldersAndEachFilesOwnTransferState() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val id = 43L
        val entries = listOf(
            DownloadArchiveEntry("音声", null),
            DownloadArchiveEntry("音声/済.wav", 4),
            DownloadArchiveEntry("音声/途中.wav", 8),
            DownloadArchiveEntry("特典/台本.txt", 16),
        )
        try {
            try {
                DownloadArchiveFiles.track(context, id, entries) { transfer ->
                    transfer.start(1)
                    transfer.counting(ByteArrayOutputStream()).write(ByteArray(4))
                    transfer.completed(1)
                    transfer.start(2)
                    transfer.counting(ByteArrayOutputStream()).write(ByteArray(3))
                    throw IOException("Upload interrupted")
                }
                fail("Expected an interrupted upload")
            } catch (failure: IOException) {
                assertEquals("Upload interrupted", failure.message)
            }

            val restored = checkNotNull(DownloadArchiveFiles.observe(context, id).first())
            assertEquals(entries, restored.entries)
            assertNull(restored.entries.first().size)

            fun file(index: Int) = archiveFileState(
                file = DownloadItemUi(
                    taskId = 1, workId = "archive", relativePath = entries[index].relativePath,
                    fileName = entries[index].relativePath.substringAfterLast('/'), targetDir = "", filePath = "",
                    state = DownloadItemState.ENQUEUED, downloaded = 0, total = checkNotNull(entries[index].size),
                    speed = 0, archiveIndex = index,
                ),
                archiveState = DownloadItemState.PAUSED,
                snapshot = restored,
            )
            assertEquals(DownloadItemState.SUCCEEDED, file(1).state)
            assertEquals(4L, file(1).downloaded)
            assertEquals(DownloadItemState.PAUSED, file(2).state)
            assertEquals(3L, file(2).downloaded)
            assertEquals(DownloadItemState.ENQUEUED, file(3).state)
            assertEquals(0L, file(3).downloaded)
        } finally {
            DownloadArchiveFiles.clear(context, id)
        }
    }
}
