package com.asmr.player.data.remote.download

import com.asmr.player.nas.LibraryWorkspace
import com.asmr.player.nas.libraryWorkRequest
import com.asmr.player.util.LocalFileOperation
import com.asmr.player.util.LocalFileScopes
import com.asmr.player.util.LocalFileOperationCoordinator
import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import androidx.work.*
import com.asmr.player.data.local.db.AppDatabaseProvider
import com.asmr.player.data.local.db.entities.DownloadTaskEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import com.asmr.player.util.LocalFileSnapshot
import com.asmr.player.util.isScannableLocalStorageEntry
import kotlinx.coroutines.withContext
import java.io.File

internal suspend fun enqueueDownloadFinalization(context: Context, task: DownloadTaskEntity) {
    if (!AppDatabaseProvider.get(context).downloadDao().isReadyForFinalization(task.id)) return
    val request = libraryWorkRequest<FinalizeDownloadTaskWorker>()
        .setInputData(workDataOf("taskKey" to task.taskKey, "taskRootDir" to task.rootDir))
        .addTag("download_finalize")
        .addTag(LibraryWorkspace.name(task.taskKey))
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        LibraryWorkspace.name("download_finalize_${task.taskKey.hashCode()}"), ExistingWorkPolicy.APPEND_OR_REPLACE, request
    )
}

/** Validates completed files and imports the album in a transaction before marking the task complete. */
class FinalizeDownloadTaskWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): ListenableWorker.Result = withContext(Dispatchers.IO) {
        val database = AppDatabaseProvider.get(applicationContext)
        val taskKey = inputData.getString("taskKey").orEmpty()
        val task = if (taskKey.isNotBlank()) database.downloadDao().getTaskByKey(taskKey)
            else database.downloadDao().getTaskByRootDir(inputData.getString("taskRootDir").orEmpty())
        if (task == null || !database.downloadDao().isReadyForFinalization(task.id)) {
            return@withContext ListenableWorker.Result.success()
        }
        val scope = LocalFileScopes(database, DownloadStorageGateway(applicationContext)).download(task)
        LocalFileOperationCoordinator.shared.withOperation(LocalFileOperation.FINALIZE_DOWNLOAD, scope = scope) {
            finalizeDownload()
        }
    }

    private suspend fun finalizeDownload(): ListenableWorker.Result {
        val taskKey = inputData.getString("taskKey").orEmpty()
        val taskTitle = inputData.getString("taskTitle").orEmpty()
        val taskSubtitle = inputData.getString("taskSubtitle").orEmpty()
        val taskRootDir = inputData.getString("taskRootDir").orEmpty()
        val albumRootDir = inputData.getString("albumRootDir").orEmpty()
        val albumTitle = inputData.getString("albumTitle").orEmpty()
        val albumCircle = inputData.getString("albumCircle").orEmpty()
        val albumCv = inputData.getString("albumCv").orEmpty()
        val albumTagsCsv = inputData.getString("albumTagsCsv").orEmpty()
        val albumCoverUrl = inputData.getString("albumCoverUrl").orEmpty()
        val albumDescription = inputData.getString("albumDescription").orEmpty()
        val albumWorkId = inputData.getString("albumWorkId").orEmpty()
        val albumRjCode = inputData.getString("albumRjCode").orEmpty()

        if (taskKey.isBlank() && taskRootDir.isBlank()) return ListenableWorker.Result.success()

        return try {
            val db = AppDatabaseProvider.get(applicationContext)
            val dao = db.downloadDao()
            val task = if (taskKey.isNotBlank()) {
                dao.getTaskByKey(taskKey)
            } else {
                dao.getTaskByRootDir(taskRootDir)
            } ?: return ListenableWorker.Result.success()

            val items = dao.getItemsForTask(task.id)
            val done = items.isNotEmpty() && items.all { it.state == WorkInfo.State.SUCCEEDED.name || it.state == DOWNLOAD_STATE_FINALIZING }
            if (!done || items.none { it.state == DOWNLOAD_STATE_FINALIZING }) return ListenableWorker.Result.success()

            val storage = DownloadStorageGateway(applicationContext)
            val resolvedAlbumRoot = task.albumRootDir
                .ifBlank { albumRootDir }
                .ifBlank { task.rootDir.ifBlank { taskRootDir } }
            val nas = LibraryWorkspace.owns(android.net.Uri.parse(resolvedAlbumRoot))
            if (nas) foregroundNasTransfer(task.title)
            suspend fun nasSnapshot() = storage.walkNasDownload(resolvedAlbumRoot).associateBy { storage.stableIdentity(it.reference) }
            var nasEntries = if (nas) nasSnapshot() else null
            val completedMarker = if (nas) nasEntries?.values?.firstOrNull { !it.isDirectory && it.relativePath == ".download_complete" }?.reference
                else storage.findFile(resolvedAlbumRoot, ".download_complete")
            val stagedNasArchives = if (nas) {
                items.filter { item ->
                    item.state == DOWNLOAD_STATE_FINALIZING && isDlsiteLosslessArchive(item.fileName) &&
                        !storage.isDocumentReference(item.filePath)
                }
            } else {
                emptyList()
            }
            val invalidItems = items.filter { item ->
                if (nas && isDlsiteLosslessArchive(item.fileName)) {
                    if (item.state == WorkInfo.State.SUCCEEDED.name) return@filter false
                    val staging = downloadStagingFile(applicationContext, item)
                    if (!staging.isFile || item.total > 0L && staging.length() != item.total) return@filter true
                    if (!storage.isDocumentReference(item.filePath)) {
                        return@filter item.filePath != staging.absolutePath ||
                            !nasLosslessContentsMatch(staging, nasEntries.orEmpty().values)
                    }
                } else if (isDlsiteLosslessArchive(item.fileName) && completedMarker != null) {
                    return@filter false
                }
                val length = if (nas) nasEntries?.get(storage.stableIdentity(item.filePath))?.takeUnless { it.isDirectory }?.sizeBytes
                    else if (storage.exists(item.filePath)) storage.size(item.filePath) else null
                length == null || (item.total > 0L && !item.hasDlsitePlayImageTransform() && length != item.total)
            }
            if (invalidItems.isNotEmpty()) {
                invalidItems.forEach { dao.updateItemState(it.workId, WorkInfo.State.FAILED.name, System.currentTimeMillis()) }
                completedMarker?.let(storage::delete)
                return ListenableWorker.Result.success()
            }
            val archive = if (storage.isDocumentReference(resolvedAlbumRoot)) {
                finalizeDlsiteLosslessArchiveInStorageIfNeeded(
                    context = applicationContext,
                    rootDir = resolvedAlbumRoot,
                    items = items,
                    storage = storage,
                    nasEntries = nasEntries?.values,
                )
            } else {
                finalizeDlsiteLosslessArchiveIfNeeded(applicationContext, File(resolvedAlbumRoot), items)
                null
            }
            if (nas && archive != null) nasEntries = nasSnapshot()

            val nasImportEntries = nasEntries?.values?.filterNot { it.reference == archive?.filePath }
            val nasSubtitles = nasImportEntries?.let { entries ->
                readNasDownloadSubtitles(
                    entries = entries.filter { isScannableLocalStorageEntry(it.relativePath, it.isDirectory) },
                    readRemote = { subtitle -> storage.openInput(subtitle.reference).use { it.readBytes() } },
                    stagingArchive = (stagedNasArchives.firstOrNull() ?: archive)?.let { downloadStagingFile(applicationContext, it) },
                )
            }
            val sourceSnapshots = if (nas) emptyMap() else (listOf(resolvedAlbumRoot) + storage.walk(resolvedAlbumRoot).map { it.reference })
                .associateWith { LocalFileSnapshot.read(applicationContext, it) }
            val (imported, coverRefresh) = db.withTransaction {
                if (!dao.isReadyForFinalization(task.id)) return@withTransaction false to null
                val cover = upsertDownloadedAlbumToLibrary(
                    db = db,
                    appContext = applicationContext,
                    rootDir = resolvedAlbumRoot,
                    taskTitle = task.title.ifBlank { taskTitle },
                    taskSubtitle = task.subtitle.ifBlank { taskSubtitle },
                    albumTitle = task.albumTitle.ifBlank { albumTitle },
                    albumCircle = task.albumCircle.ifBlank { albumCircle },
                    albumCv = task.albumCv.ifBlank { albumCv },
                    albumTagsCsv = task.albumTagsCsv.ifBlank { albumTagsCsv },
                    albumTagDetailsJson = task.albumTagDetailsJson,
                    albumCoverUrl = task.albumCoverUrl.ifBlank { albumCoverUrl },
                    albumDescription = task.albumDescription.ifBlank { albumDescription },
                    albumWorkId = task.albumWorkId.ifBlank { albumWorkId },
                    albumRjCode = task.albumRjCode.ifBlank { albumRjCode },
                    documentEntries = nasImportEntries,
                    documentSubtitles = nasSubtitles,
                )
                sourceSnapshots.forEach { (reference, snapshot) -> snapshot.requireUnchanged(applicationContext, reference) }
                if (nas) {
                    if (completedMarker == null) storage.markNasDownloadComplete(resolvedAlbumRoot)
                } else {
                    runCatching {
                        if (storage.isDocumentReference(resolvedAlbumRoot)) {
                            storage.ensureFile(resolvedAlbumRoot, ".download_complete", "application/octet-stream")
                        } else {
                            val marker = File(resolvedAlbumRoot, ".download_complete")
                            if (!marker.exists()) marker.createNewFile()
                        }
                        Unit
                    }
                }
                dao.finishFinalizingItems(task.id, System.currentTimeMillis())
                true to cover
            }
            if (!imported) return ListenableWorker.Result.success()
            coverRefresh?.enqueue(applicationContext)
            archive?.let { storage.delete(it.filePath) }
            (stagedNasArchives + listOfNotNull(archive)).forEach { item ->
                downloadStagingFile(applicationContext, item).delete()
            }
            ListenableWorker.Result.success()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            if (LibraryWorkspace.nas && failure.isTransientNasTransferFailure() && runAttemptCount < 3) {
                return ListenableWorker.Result.retry()
            }
            Log.w("DownloadFinalization", "Unable to finalize work $id, task $taskKey", failure)
            AppDatabaseProvider.get(applicationContext).downloadDao()
                .failFinalizingItems(taskKey, System.currentTimeMillis(), if (LibraryWorkspace.nas) DOWNLOAD_STATE_IMPORT_FAILED else WorkInfo.State.FAILED.name)
            ListenableWorker.Result.failure()
        }
    }
}
