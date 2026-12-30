package com.asmr.player.data.remote.download

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.room.withTransaction
import androidx.work.WorkInfo
import com.asmr.player.data.local.db.AppDatabase
import com.asmr.player.data.local.db.entities.DownloadItemEntity
import com.asmr.player.data.local.db.entities.DownloadTaskEntity
import com.asmr.player.domain.model.AlbumTagCodec
import com.asmr.player.domain.model.mergeAlbumTags
import com.asmr.player.nas.LibraryWorkspace
import com.asmr.player.nas.hasLargeWebDavIndex
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val directoryCoordinator: DownloadDirectoryCoordinator,
    private val storage: DownloadStorageGateway,
) {
    private val dao get() = database.downloadDao()

    private data class BatchFile(val relativePath: String, val source: RelativeDownloadItem) {
        val name get() = relativePath.substringAfterLast('/')
        val directory get() = relativePath.substringBeforeLast('/', "")
    }

    private data class PreparedFile(
        val file: BatchFile,
        val targetDirectory: String,
        val remoteOrLocal: DownloadStorageGateway.ExistingFile?,
        val stagedBytes: Long?,
    )

    suspend fun enqueueBatch(request: DownloadBatchRequest): EnqueueDownloadBatchResult =
        checkNotNull(DownloadBatchOperations.prepare(request.logicalTaskKey) { enqueuePreparedBatch(request) })

    internal suspend fun enqueuePreparedBatch(request: DownloadBatchRequest): EnqueueDownloadBatchResult {
        if (request.items.isEmpty()) return EnqueueDownloadBatchResult.Accepted(0)
        val albumDirectory = request.albumDirectoryName.replace('\\', '/').trim('/').ifBlank { "download" }
        if (albumDirectory.contains('/') || albumDirectory == "." || albumDirectory == "..") {
            return EnqueueDownloadBatchResult.DirectoryUnavailable
        }
        val files = request.items.map { item ->
            val segments = item.relativePath.replace('\\', '/').split('/').filter(String::isNotBlank)
            if (segments.any { it == "." || it == ".." }) return EnqueueDownloadBatchResult.DirectoryUnavailable
            BatchFile(segments.joinToString("/").ifBlank { "download.bin" }, item)
        }.distinctBy(BatchFile::relativePath)
        val localDefaultRoot = DownloadDestinationStore(context).defaultDestination().root
        val localAlbumPath = File(localDefaultRoot, albumDirectory).absolutePath
        return directoryCoordinator.withDirectoryLock(
            scopeFactory = { destination ->
                directoryCoordinator.plannedAlbumScope(
                    destination, localAlbumPath,
                    listOf(request.albumRjCode, request.albumWorkId, request.albumTitle, request.logicalTaskKey),
                )
            },
        ) { destination ->
            try {
                if (destination is DownloadDestination.DocumentTree && !storage.hasPersistedWritePermission(destination.root)) {
                    return@withDirectoryLock EnqueueDownloadBatchResult.DirectoryUnavailable
                }
                enqueueLocked(request, albumDirectory, destination, files)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("DownloadManager", "Unable to enqueue ${files.size} download items", failure)
                EnqueueDownloadBatchResult.DirectoryUnavailable
            }
        }
    }

    private suspend fun enqueueLocked(
        request: DownloadBatchRequest,
        albumDirectory: String,
        destination: DownloadDestination,
        files: List<BatchFile>,
    ): EnqueueDownloadBatchResult {
        val logicalKey = request.logicalTaskKey
        val destinationKey = storage.stableIdentity(destination.root).hashCode().toUInt().toString(16)
        val taskKey = "$logicalKey@$destinationKey"
        val existingTask = dao.getTaskByKey(taskKey)
        val existing = existingTask?.let { dao.getItemsForTask(it.id).associateBy(DownloadItemEntity::relativePath) }.orEmpty()
        val adding = files.filter { existing[it.relativePath]?.state !in activeStates }
        if (adding.isEmpty()) return EnqueueDownloadBatchResult.TaskBlocked


        val groups = adding.groupBy { file ->
            if (file.directory.isEmpty()) albumDirectory else "$albumDirectory/${file.directory}"
        }
        val nas = LibraryWorkspace.owns(Uri.parse(destination.root))
        val requested = groups.mapValues { (_, group) ->
            group.filterNot { nas && isDlsiteLosslessArchive(it.name) }.mapTo(mutableSetOf(), BatchFile::name)
        }
        val exactFolder = if (nas) exactLookupFolder(destination.root, albumDirectory, requested) else null
        val folders = storage.batchFolders(destination.root, requested, exactFolder)
        val albumRoot = folders.resolve(albumDirectory)
        val prepared = groups.flatMap { (parent, group) ->
            val directory = folders.resolve(parent)
            val found = folders.existingFiles(directory, requested.getValue(parent))
            group.map { file ->
                val stagedBytes = existing[file.relativePath]
                    ?.let { downloadStagingFile(context, it) }?.takeIf(File::isFile)?.length()
                PreparedFile(file, directory, found[file.name], stagedBytes)
            }
        }
        currentCoroutineContext().ensureActive()
        // Once publication starts, finish the short transaction before the task control reads the batch.
        return withContext(NonCancellable) {
            val published = database.withTransaction {
                val task = dao.getTaskByKey(taskKey)
                val previous = task?.let { dao.getItemsForTask(it.id).associateBy(DownloadItemEntity::relativePath) }.orEmpty()
                val ready = prepared.filter { previous[it.file.relativePath]?.state !in activeStates }
                if (ready.isEmpty()) return@withTransaction null

                val now = System.currentTimeMillis()
                val metadata = DownloadTaskEntity(
                    taskKey = taskKey,
                    logicalTaskKey = logicalKey,
                    title = logicalKey.removePrefix("album:").ifBlank { albumDirectory },
                    subtitle = request.taskSubtitle.trim(),
                    rootDir = albumRoot,
                    destinationRoot = destination.root,
                    albumRootDir = albumRoot,
                    albumTitle = request.albumTitle.trim().take(200),
                    albumCircle = request.albumCircle.trim().take(200),
                    albumCv = request.albumCv.trim().take(400),
                    albumTagsCsv = request.albumTagsCsv.trim().take(1200),
                    albumTagDetailsJson = request.albumTagDetailsJson,
                    albumCoverUrl = request.albumCoverUrl.trim().take(800),
                    albumWorkId = request.albumWorkId.trim().take(40),
                    albumRjCode = request.albumRjCode.trim().take(40),
                    createdAt = now,
                    updatedAt = now,
                )
                val current = if (task == null) {
                    metadata.copy(id = dao.insertTask(metadata))
                } else {
                    mergeTaskMetadata(task, metadata)
                }
                val items = ready.map { entry -> entry.toEntity(current.id, previous[entry.file.relativePath], now) }
                dao.upsertItems(items)
                if (items.any { it.state == DOWNLOAD_STATE_FINALIZING } &&
                    ready.any { previous[it.file.relativePath]?.state == DOWNLOAD_STATE_IMPORT_FAILED }
                ) {
                    dao.retryAlbumImport(current.id, now)
                }
                current to items.size
            } ?: return@withContext EnqueueDownloadBatchResult.TaskBlocked
            enqueueDownloadFinalization(context, published.first)
            DownloadQueueCoordinator.requestSchedule(context)
            EnqueueDownloadBatchResult.Accepted(published.second)
        }
    }

    private suspend fun exactLookupFolder(
        root: String,
        albumDirectory: String,
        requested: Map<String, Set<String>>,
    ): String? {
        val folder = requested.entries.singleOrNull()?.takeIf { it.value.size in 2..4 } ?: return null
        val albumRoot = storage.nasBatchChildReference(root, albumDirectory)
        val albums = database.albumDao()
        val album = albums.getAlbumsByDownloadPathOnce(albumRoot).firstOrNull()
            ?: albums.getAlbumByPathOnce(albumRoot)
            ?: return null
        return folder.key.takeIf { database.localTreeCacheDao().hasLargeWebDavIndex(album.id, albumRoot) }
    }

    private fun PreparedFile.toEntity(taskId: Long, previous: DownloadItemEntity?, now: Long): DownloadItemEntity {
        if (previous?.state == DOWNLOAD_STATE_IMPORT_FAILED) {
            return previous.copy(state = DOWNLOAD_STATE_FINALIZING, updatedAt = now)
        }
        val source = file.source
        val transform = source.dlsitePlayImageSeed != null &&
            (source.dlsitePlayImageWidth ?: 0) > 0 && (source.dlsitePlayImageHeight ?: 0) > 0
        val foundSize = remoteOrLocal?.size ?: 0L
        val reuse = foundSize > 0L && (previous == null || previous.state == WorkInfo.State.SUCCEEDED.name) &&
            (previous == null || previous.total <= 0L || transform || previous.total == foundSize)
        if (reuse && previous != null) {
            return previous.copy(
                state = DOWNLOAD_STATE_FINALIZING,
                targetDir = targetDirectory,
                filePath = checkNotNull(remoteOrLocal).reference,
                downloaded = foundSize,
                total = foundSize,
                speed = 0L,
                updatedAt = now,
            )
        }
        return DownloadItemEntity(
            id = previous?.id ?: 0L,
            taskId = taskId,
            workId = previous?.workId ?: "${if (reuse) "local" else "queued"}_${UUID.randomUUID()}",
            url = source.url,
            relativePath = file.relativePath,
            fileName = file.name,
            targetDir = targetDirectory,
            filePath = remoteOrLocal?.reference ?: if (storage.isDocumentReference(targetDirectory)) "" else
                File(targetDirectory, file.name).absolutePath,
            state = if (reuse) DOWNLOAD_STATE_FINALIZING else DOWNLOAD_STATE_QUEUED,
            downloaded = if (reuse) foundSize else stagedBytes ?: foundSize,
            total = if (reuse) foundSize else previous?.total ?: -1L,
            speed = 0L,
            createdAt = previous?.createdAt ?: now,
            updatedAt = now,
            dlsitePlayImageSeed = source.dlsitePlayImageSeed.takeIf { transform },
            dlsitePlayImageWidth = source.dlsitePlayImageWidth.takeIf { transform },
            dlsitePlayImageHeight = source.dlsitePlayImageHeight.takeIf { transform },
        )
    }

    private suspend fun mergeTaskMetadata(task: DownloadTaskEntity, incoming: DownloadTaskEntity): DownloadTaskEntity {
        val updated = task.copy(
            subtitle = task.subtitle.ifBlank { incoming.subtitle },
            albumTitle = task.albumTitle.ifBlank { incoming.albumTitle },
            albumCircle = task.albumCircle.ifBlank { incoming.albumCircle },
            albumCv = task.albumCv.ifBlank { incoming.albumCv },
            albumTagsCsv = task.albumTagsCsv.ifBlank { incoming.albumTagsCsv },
            albumTagDetailsJson = AlbumTagCodec.encode(mergeAlbumTags(
                AlbumTagCodec.decode(task.albumTagDetailsJson), AlbumTagCodec.decode(incoming.albumTagDetailsJson),
            )),
            albumCoverUrl = task.albumCoverUrl.ifBlank { incoming.albumCoverUrl },
            albumWorkId = task.albumWorkId.ifBlank { incoming.albumWorkId },
            albumRjCode = task.albumRjCode.ifBlank { incoming.albumRjCode },
        )
        if (updated != task) {
            dao.updateTaskMetadata(
                taskId = task.id, subtitle = updated.subtitle, albumTitle = updated.albumTitle,
                albumCircle = updated.albumCircle, albumCv = updated.albumCv, albumTagsCsv = updated.albumTagsCsv,
                albumTagDetailsJson = updated.albumTagDetailsJson, albumCoverUrl = updated.albumCoverUrl,
                albumDescription = updated.albumDescription, albumWorkId = updated.albumWorkId,
                albumRjCode = updated.albumRjCode, updatedAt = incoming.updatedAt,
            )
        }
        return updated
    }

    private companion object {
        val activeStates = setOf(
            WorkInfo.State.RUNNING.name, WorkInfo.State.ENQUEUED.name, WorkInfo.State.BLOCKED.name,
            DOWNLOAD_STATE_QUEUED, DOWNLOAD_STATE_FINALIZING,
        )
    }
}
