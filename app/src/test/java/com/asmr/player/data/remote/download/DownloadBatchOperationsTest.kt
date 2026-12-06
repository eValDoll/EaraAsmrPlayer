package com.asmr.player.data.remote.download

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadBatchOperationsTest {
    @Test
    fun stoppingAnAlbumCancelsItsPreparationAndBlocksNewItemsUntilControlFinishes() = runTest {
        val key = "album:RJ123456"
        val started = CompletableDeferred<Unit>()
        var committed = false
        val preparing = launch {
            DownloadBatchOperations.prepare(key) {
                started.complete(Unit)
                awaitCancellation()
            }
            committed = true
        }
        started.await()

        DownloadBatchOperations.control(key) {
            assertEquals(EnqueueDownloadBatchResult.TaskBlocked, DownloadBatchOperations.prepare(key) {
                error("The stopped batch must not publish")
            })
            assertEquals(EnqueueDownloadBatchResult.Accepted(1), DownloadBatchOperations.prepare("album:RJ123457") {
                EnqueueDownloadBatchResult.Accepted(1)
            })
        }
        preparing.join()
        assertTrue(preparing.isCancelled)
        assertFalse(committed)
        assertEquals(EnqueueDownloadBatchResult.Accepted(1), DownloadBatchOperations.prepare(key) {
            EnqueueDownloadBatchResult.Accepted(1)
        })
    }

    @Test
    fun stoppingAllAlbumsCancelsPendingBatchesAndClosesAdmission() = runTest {
        val keys = listOf("album:RJ123458", "album:RJ123459")
        val started = keys.map { CompletableDeferred<Unit>() }
        val jobs = keys.zip(started).map { (key, started) ->
            launch {
                DownloadBatchOperations.prepare(key) {
                    started.complete(Unit)
                    awaitCancellation()
                }
            }
        }
        started.forEach { it.await() }

        DownloadBatchOperations.control {
            assertEquals(EnqueueDownloadBatchResult.TaskBlocked, DownloadBatchOperations.prepare("album:RJ123460") {
                error("No new batch should enter while stopping all downloads")
            })
        }
        jobs.forEach { it.join() }
        assertTrue(jobs.all { it.isCancelled })
    }
}
