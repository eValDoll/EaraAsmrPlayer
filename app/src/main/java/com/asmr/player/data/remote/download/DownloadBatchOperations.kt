package com.asmr.player.data.remote.download

import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.job

/** Orders task controls against preparation, including work that is still checking the source or NAS. */
internal object DownloadBatchOperations {
    private val pending = mutableMapOf<String, Job>()
    private val controls = mutableMapOf<String?, Int>()

    suspend fun prepare(key: String, action: suspend () -> EnqueueDownloadBatchResult?): EnqueueDownloadBatchResult? =
        coroutineScope {
            val job = coroutineContext.job
            synchronized(this@DownloadBatchOperations) {
                if (key in pending || key in controls || null in controls) {
                    return@coroutineScope EnqueueDownloadBatchResult.TaskBlocked
                }
                pending[key] = job
            }
            try {
                action()
            } finally {
                synchronized(this@DownloadBatchOperations) { pending.remove(key, job) }
            }
        }

    suspend fun <T> control(key: String? = null, action: suspend () -> T): T {
        val preparing = synchronized(this) {
            controls[key] = (controls[key] ?: 0) + 1
            if (key == null) pending.values.toList() else listOfNotNull(pending[key])
        }
        try {
            preparing.forEach { it.cancel() }
            preparing.forEach { it.join() }
            return action()
        } finally {
            synchronized(this) {
                val remaining = controls.getValue(key) - 1
                if (remaining == 0) controls.remove(key) else controls[key] = remaining
            }
        }
    }
}
