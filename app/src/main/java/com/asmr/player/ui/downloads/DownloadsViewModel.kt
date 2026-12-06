package com.asmr.player.ui.downloads

import com.asmr.player.i18n.appString
import com.asmr.player.R
import com.asmr.player.data.remote.download.NasUploadProgress
import com.asmr.player.data.remote.download.DownloadArchiveEntry
import com.asmr.player.data.remote.download.DownloadArchiveFiles
import com.asmr.player.data.remote.download.DownloadArchiveSnapshot
import com.asmr.player.data.remote.download.isDlsiteLosslessArchive
import com.asmr.player.nas.webDavFiles
import com.asmr.player.nas.LibraryWorkspace
import com.asmr.player.nas.libraryWorkRequest
import com.asmr.player.util.LocalFileScopes
import com.asmr.player.util.LocalFileOperation
import com.asmr.player.util.tryBeginFileMutation
import com.asmr.player.util.withDownloadDeletion
import com.asmr.player.util.LocalFileOperationCoordinator
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import androidx.work.WorkInfo
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkManager
import com.asmr.player.data.local.db.AppDatabaseProvider
import com.asmr.player.data.local.db.dao.AlbumDao
import com.asmr.player.data.local.db.dao.DownloadDao
import com.asmr.player.data.local.db.dao.TrackDao
import com.asmr.player.data.local.db.entities.DownloadTaskEntity
import com.asmr.player.data.local.library.deleteLibraryAlbum
import com.asmr.player.data.local.library.deleteLibraryTracks
import com.asmr.player.data.remote.download.DOWNLOAD_STATE_IMPORT_FAILED
import com.asmr.player.data.remote.download.enqueueDownloadFinalization
import com.asmr.player.data.remote.download.DOWNLOAD_STATE_FINALIZING
import com.asmr.player.data.remote.download.DOWNLOAD_STATE_QUEUED
import com.asmr.player.data.remote.download.DownloadQueueCoordinator
import com.asmr.player.data.remote.download.DownloadBatchOperations
import com.asmr.player.data.remote.download.DownloadPreparationCoordinator
import com.asmr.player.data.remote.download.DownloadDestination
import com.asmr.player.data.remote.download.DownloadDestinationStore
import com.asmr.player.data.remote.download.DownloadStorageGateway
import com.asmr.player.data.remote.download.FinalizeDownloadTaskWorker
import com.asmr.player.data.remote.download.downloadStagingFile
import com.asmr.player.data.remote.download.dlsitePlayImagePartFile
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID
import androidx.work.workDataOf
import javax.inject.Inject
import com.asmr.player.util.MessageManager
import com.asmr.player.subtitle.SubtitleFailureMessages
import com.asmr.player.subtitle.SubtitleItemState
import com.asmr.player.subtitle.SubtitleTaskRepository
import com.asmr.player.subtitle.SubtitleTaskUi
import com.asmr.player.subtitle.SubtitleTranslationTarget
import kotlin.math.max
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

private const val AlbumCoverQueryBatchSize = 900

enum class DownloadItemState {
    ENQUEUED,
    RUNNING,
    FINALIZING,
    SUCCEEDED,
    FAILED,
    PAUSED,
    CANCELLED
}

data class DownloadItemUi(
    val taskId: Long,
    val workId: String,
    val relativePath: String,
    val fileName: String,
    val targetDir: String,
    val filePath: String,
    val state: DownloadItemState,
    val downloaded: Long,
    val total: Long,
    val speed: Long,
    val itemId: Long = 0L,
    val archiveIndex: Int? = null,
)

data class DownloadTaskUi(
    val taskId: Long,
    val taskKey: String,
    val title: String,
    val subtitle: String,
    val rootDir: String,
    val state: DownloadItemState,
    val progressFraction: Float?,
    val hasUnknownTotalRunning: Boolean,
    val downloadedBytes: Long,
    val totalBytes: Long?,
    val speed: Long,
    val albumCover: TaskAlbumCoverUi,
    val items: List<DownloadItemUi>
)

internal fun archiveFileState(
    file: DownloadItemUi,
    archiveState: DownloadItemState,
    snapshot: DownloadArchiveSnapshot,
): DownloadItemUi {
    val index = checkNotNull(file.archiveIndex)
    val active = snapshot.activeFile?.takeIf { it.index == index }
    val complete = archiveState == DownloadItemState.SUCCEEDED || snapshot.isComplete(index)
    val state = when {
        complete -> DownloadItemState.SUCCEEDED
        active == null -> DownloadItemState.ENQUEUED
        archiveState == DownloadItemState.FINALIZING -> DownloadItemState.RUNNING
        else -> archiveState
    }
    return file.copy(
        state = state,
        downloaded = if (complete) file.total else active?.sent ?: 0L,
        speed = if (state == DownloadItemState.RUNNING) active?.speed ?: 0L else 0L,
    )
}

internal suspend fun completedArchiveFiles(context: Context, root: String): DownloadArchiveSnapshot? =
    withContext(Dispatchers.IO) {
        if (root.isBlank()) return@withContext null
        val files = if (LibraryWorkspace.owns(Uri.parse(root))) {
            val db = AppDatabaseProvider.get(context)
            val album = db.albumDao().getAlbumsByDownloadPathOnce(root).firstOrNull()
                ?: db.albumDao().getAlbumByPathOnce(root)
            album?.let {
                try {
                    db.localTreeCacheDao().webDavFiles(it.id, root)
                } catch (_: android.database.sqlite.SQLiteException) {
                    null
                }
            }?.map { DownloadArchiveEntry(it.relativePath, it.size) }.orEmpty()
        } else {
            DownloadStorageGateway(context).walk(root).map {
                DownloadArchiveEntry(it.relativePath, if (it.isDirectory) null else it.sizeBytes)
            }
        }
        files.filterNot {
            val name = it.relativePath.substringAfterLast('/')
            name == ".download_complete" || name == ".nomedia" || isDlsiteLosslessArchive(name)
        }.takeIf { it.isNotEmpty() }?.let { DownloadArchiveSnapshot(it) }
    }

internal fun albumUploadFraction(items: List<DownloadItemUi>, uploads: Map<String, NasUploadProgress>): Float? {
    if (uploads.isEmpty()) return null
    var totalBytes = 0L
    var sentBytes = 0L
    var fileFractions = 0.0
    var allSizesKnown = true
    for (item in items) {
        val upload = uploads[item.workId]
        val published = item.state == DownloadItemState.FINALIZING || item.state == DownloadItemState.SUCCEEDED
        val size = upload?.total ?: item.total
        val sent = upload?.sent ?: if (published) size else 0L
        if (size > 0) {
            totalBytes += size
            sentBytes += sent
            fileFractions += sent.toDouble() / size
        } else if (published) {
            fileFractions += 1.0
        } else {
            allSizesKnown = false
        }
    }
    return if (allSizesKnown && totalBytes > 0) (sentBytes.toDouble() / totalBytes).toFloat()
    else (fileFractions / items.size).toFloat()
}

internal fun resolveDownloadTaskState(items: List<DownloadItemUi>): DownloadItemState = when {
    items.any { it.state == DownloadItemState.RUNNING || it.state == DownloadItemState.ENQUEUED } -> DownloadItemState.RUNNING
    items.any { it.state == DownloadItemState.FAILED } -> DownloadItemState.FAILED
    items.isNotEmpty() && items.all { it.state == DownloadItemState.SUCCEEDED } -> DownloadItemState.SUCCEEDED
    items.any { it.state == DownloadItemState.PAUSED } -> DownloadItemState.PAUSED
    items.any { it.state == DownloadItemState.FINALIZING } -> DownloadItemState.RUNNING
    items.isNotEmpty() && items.all { it.state == DownloadItemState.CANCELLED } -> DownloadItemState.CANCELLED
    else -> DownloadItemState.ENQUEUED
}

data class TaskAlbumCoverUi(
    val coverThumbPath: String = "",
    val coverPath: String = "",
    val coverUrl: String = ""
)

private fun TaskAlbumCoverUi.hasSource(): Boolean =
    coverThumbPath.isNotBlank() || coverPath.isNotBlank() || coverUrl.isNotBlank()

data class TranslationSubtitleUi(
    val trackId: Long,
    val title: String,
    val subtitleCount: Int
)

data class TranslationSubtitleGroupUi(
    val rjCode: String,
    val title: String,
    val albumCover: TaskAlbumCoverUi,
    val subtitles: List<TranslationSubtitleUi>
)

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadDao: DownloadDao,
    private val trackDao: TrackDao,
    private val albumDao: AlbumDao,
    private val messageManager: MessageManager,
    private val downloadStorage: DownloadStorageGateway,
    private val downloadDestinationStore: DownloadDestinationStore,
    private val downloadPreparation: DownloadPreparationCoordinator,
) : ViewModel() {
    val onlineAudioDownloadConfirmation = downloadPreparation.onlineAudioConfirmation

    fun confirmOnlineAudioDownload() = downloadPreparation.confirmOnlineAudio()

    fun cancelOnlineAudioDownload() = downloadPreparation.cancelOnlineAudio()

    private val fileScopes by lazy { LocalFileScopes(AppDatabaseProvider.get(context), downloadStorage) }
    private val workManager by lazy { WorkManager.getInstance(context) }
    private val subtitleTaskRepository = SubtitleTaskRepository.get(context)

    val downloadDestination: StateFlow<DownloadDestination> = downloadDestinationStore.destination
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            downloadDestinationStore.defaultDestination(),
        )

    val tasks: StateFlow<List<DownloadTaskUi>> =
        combine(
            downloadDao.observeTasksWithItems(),
            downloadDao.observeTaskAlbumCovers()
        ) { list, albumCoverRows ->
            val albumCoversByTaskId = albumCoverRows.groupBy { it.taskId }
            list.map { taskWithItems ->
                val task = taskWithItems.task
                val items = taskWithItems.items.map { item ->
                    val state = when (item.state) {
                        "PAUSED" -> DownloadItemState.PAUSED
                        DOWNLOAD_STATE_IMPORT_FAILED -> DownloadItemState.FAILED
                        DOWNLOAD_STATE_FINALIZING -> DownloadItemState.FINALIZING
                        DOWNLOAD_STATE_QUEUED -> DownloadItemState.ENQUEUED
                        else -> when (runCatching { WorkInfo.State.valueOf(item.state) }.getOrDefault(WorkInfo.State.ENQUEUED)) {
                            WorkInfo.State.RUNNING -> DownloadItemState.RUNNING
                            WorkInfo.State.SUCCEEDED -> DownloadItemState.SUCCEEDED
                            WorkInfo.State.FAILED -> DownloadItemState.FAILED
                            WorkInfo.State.CANCELLED -> DownloadItemState.CANCELLED
                            else -> DownloadItemState.ENQUEUED
                        }
                    }
                    DownloadItemUi(
                        taskId = item.taskId,
                        workId = item.workId,
                        relativePath = item.relativePath,
                        fileName = item.fileName,
                        targetDir = item.targetDir,
                        filePath = item.filePath,
                        state = state,
                        downloaded = item.downloaded,
                        total = item.total,
                        speed = item.speed,
                        itemId = item.id,
                    )
                }.sortedBy { it.relativePath }

                val allSucceeded = items.isNotEmpty() && items.all { it.state == DownloadItemState.SUCCEEDED }
                val state = resolveDownloadTaskState(items)

                val hasUnknownTotalRunning = items.any {
                    (it.state == DownloadItemState.RUNNING || it.state == DownloadItemState.ENQUEUED) && it.total <= 0
                }
                val progressFraction = resolveTaskProgress(
                    items = items,
                    allSucceeded = allSucceeded,
                    hasUnknownTotalRunning = hasUnknownTotalRunning
                )
                val downloadedBytes = items.sumOf { it.downloaded.coerceAtLeast(0L) }
                val totalBytes = resolveTaskTotalBytes(
                    items = items,
                    allSucceeded = allSucceeded,
                    hasUnknownTotalRunning = hasUnknownTotalRunning
                )
                val speed = items.sumOf { item ->
                    if (item.state == DownloadItemState.RUNNING) item.speed.coerceAtLeast(0L) else 0L
                }

                val albumCover = albumCoversByTaskId[task.id]
                    .orEmpty()
                    .asSequence()
                    .map { row ->
                        TaskAlbumCoverUi(
                            coverThumbPath = row.coverThumbPath,
                            coverPath = row.coverPath,
                            coverUrl = row.coverUrl
                        )
                    }
                    .firstOrNull { it.hasSource() }
                    ?: TaskAlbumCoverUi(coverUrl = task.albumCoverUrl)
                DownloadTaskUi(
                    taskId = task.id,
                    taskKey = task.taskKey,
                    title = task.title,
                    subtitle = task.subtitle,
                    rootDir = task.rootDir,
                    state = state,
                    progressFraction = progressFraction,
                    hasUnknownTotalRunning = hasUnknownTotalRunning,
                    downloadedBytes = downloadedBytes,
                    totalBytes = totalBytes,
                    speed = speed,
                    albumCover = albumCover,
                    items = items
                )
            }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val translationSubtitleGroups: StateFlow<List<TranslationSubtitleGroupUi>> =
        trackDao.observeSubtitleTrackSummaries()
            .map { rows ->
                rows.groupBy { row ->
                    row.rjCode.trim()
                        .ifBlank { row.workId.trim() }
                        .ifBlank { appString(R.string.ui_unknown_work_number) }
                }.map { (rjCode, groupRows) ->
                    TranslationSubtitleGroupUi(
                        rjCode = rjCode,
                        title = groupRows.firstOrNull()?.albumTitle.orEmpty(),
                        albumCover = groupRows.asSequence()
                            .map { row ->
                                TaskAlbumCoverUi(
                                    coverThumbPath = row.coverThumbPath,
                                    coverPath = row.coverPath,
                                    coverUrl = row.coverUrl
                                )
                            }
                            .firstOrNull { it.hasSource() }
                            ?: TaskAlbumCoverUi(),
                        subtitles = groupRows.map { row ->
                            TranslationSubtitleUi(
                                trackId = row.trackId,
                                title = row.trackTitle.ifBlank { appString(R.string.ui_local_subtitles) },
                                subtitleCount = row.subtitleCount
                            )
                        }
                    )
            }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // 字幕任务列表与顶栏常驻的 activeSubtitleTaskCount 共享同一份 stateIn 缓存：
    // 顶栏在主页面上已持续收集该流，进入「任务管理」时 subtitleTasks 直接命中缓存，
    // 不再在转场中途发起重复的 Room 查询并触发整页重组。
    private val subtitleTaskList: StateFlow<List<SubtitleTaskUi>> = subtitleTaskRepository.tasks
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    internal val subtitleTasks: StateFlow<List<SubtitleTaskUi>> = subtitleTaskList

    /** 正在执行作品级最终润色的作品 rjCode 集合。 */
    internal val polishingRjCodes: StateFlow<Set<String>> = subtitleTaskRepository.polishingRjCodes

    suspend fun loadTranslationAlbumCovers(trackIds: List<Long>): Map<Long, TaskAlbumCoverUi> {
        if (trackIds.isEmpty()) return emptyMap()
        return withContext(Dispatchers.IO) {
            val normalizedTrackIds = trackIds
                .filter { it > 0L }
                .distinct()
            val rows = buildList {
                normalizedTrackIds.chunked(AlbumCoverQueryBatchSize).forEach { ids ->
                    addAll(trackDao.getAlbumCoversForTracks(ids))
                }
            }
            rows.associate { row ->
                row.trackId to TaskAlbumCoverUi(
                    coverThumbPath = row.coverThumbPath,
                    coverPath = row.coverPath,
                    coverUrl = row.coverUrl
                )
            }
        }
    }

    val activeSubtitleTaskCount: StateFlow<Int> = subtitleTaskList
        .map { tasks ->
            tasks.sumOf { task ->
                task.items.count { item ->
                    item.state !in setOf(
                        SubtitleItemState.PAUSED,
                        SubtitleItemState.INTERRUPTED,
                        SubtitleItemState.FAILED
                    )
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private fun resolveTaskProgress(
        items: List<DownloadItemUi>,
        allSucceeded: Boolean,
        hasUnknownTotalRunning: Boolean
    ): Float? {
        if (allSucceeded) return 1f
        if (items.isEmpty()) return null

        val hasResolvableTotalsForAllItems = items.all { item ->
            item.total > 0L || item.state == DownloadItemState.SUCCEEDED
        }
        if (hasResolvableTotalsForAllItems) {
            val resolvedTotal = items.sumOf { item ->
                when {
                    item.total > 0L -> item.total
                    item.state == DownloadItemState.SUCCEEDED -> item.downloaded.coerceAtLeast(0L)
                    else -> 0L
                }
            }
            if (resolvedTotal > 0L) {
                val resolvedDownloaded = items.sumOf { item ->
                    when {
                        item.total > 0L -> item.downloaded.coerceIn(0L, item.total)
                        item.state == DownloadItemState.SUCCEEDED -> item.downloaded.coerceAtLeast(0L)
                        else -> 0L
                    }
                }
                return (resolvedDownloaded.toDouble() / resolvedTotal.toDouble()).toFloat().coerceIn(0f, 1f)
            }
        }

        val totalItems = items.size.toDouble()
        val aggregateProgress = items.sumOf { item ->
            when {
                item.state == DownloadItemState.SUCCEEDED -> 1.0
                item.total > 0L -> item.downloaded.coerceIn(0L, item.total).toDouble() / item.total.toDouble()
                else -> 0.0
            }
        } / totalItems

        if (aggregateProgress <= 0.0 && hasUnknownTotalRunning) return null
        return aggregateProgress.toFloat().coerceIn(0f, 1f)
    }

    private fun resolveTaskTotalBytes(
        items: List<DownloadItemUi>,
        allSucceeded: Boolean,
        hasUnknownTotalRunning: Boolean
    ): Long? {
        if (items.isEmpty()) return null

        if (allSucceeded) {
            return items.sumOf { item -> max(item.total, item.downloaded).coerceAtLeast(0L) }
        }

        // A file's size is fixed once the server reports it, so the task total is
        // simply the sum of the known item sizes and must never fluctuate while a
        // download is in progress. If an active item's size is still unknown, we
        // cannot present a trustworthy denominator, so hide it and let the UI show
        // an indeterminate state instead of a changing estimate.
        if (hasUnknownTotalRunning) return null

        return items.sumOf { item ->
            when {
                item.total > 0L -> item.total
                item.state == DownloadItemState.SUCCEEDED -> item.downloaded.coerceAtLeast(0L)
                else -> 0L
            }
        }.takeIf { it > 0L }
    }


    fun cancelItem(workId: String) = launchDownloadControl {
        stopDownloadItem(workId, WorkInfo.State.CANCELLED.name)
    }

    fun pauseItem(workId: String) = launchDownloadControl {
        stopDownloadItem(workId, "PAUSED")
    }

    private fun launchDownloadControl(action: suspend () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                android.util.Log.w("DownloadControl", "Unable to update download task", failure)
                messageManager.showError(appString(R.string.ui_operation_failed_please_try_again_later))
            } finally {
                DownloadQueueCoordinator.requestSchedule(context)
            }
        }
    }


    private suspend fun stopDownloadItem(workId: String, state: String) {
        if (downloadDao.stopInterruptibleItem(workId, state, System.currentTimeMillis()) > 0) {
            stopDownloadWork(workId)
        }
    }

    private fun stopDownloadWork(workId: String) {
        runCatching { UUID.fromString(workId) }.getOrNull()?.let { workManager.cancelWorkById(it) }
    }

    fun resumeItem(workId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            resumeDownloadItem(workId)
            DownloadQueueCoordinator.requestSchedule(context)
        }
    }

    private suspend fun resumeDownloadItem(workId: String) {
        val candidate = downloadDao.getItemByWorkId(workId) ?: return
        if (candidate.state == DOWNLOAD_STATE_IMPORT_FAILED) {
            if (downloadDao.retryAlbumImport(candidate.taskId, System.currentTimeMillis()) > 0) {
                downloadDao.getTaskById(candidate.taskId)?.let { enqueueDownloadFinalization(context, it) }
            }
            return
        }
        val resource = downloadStorage.stableIdentity(candidate.targetDir) + "/" + candidate.fileName
        val task = downloadDao.getTaskById(candidate.taskId) ?: return
        val fileLease = LocalFileOperationCoordinator.shared.tryAcquire(
            LocalFileOperation.DOWNLOAD, resource, fileScopes.download(task)
        ) ?: run {
            messageManager.showInfo(LocalFileOperationCoordinator.BUSY_MESSAGE)
            return
        }
        try {
            val item = downloadDao.getItemByWorkId(workId) ?: return
            if (item.state !in setOf("PAUSED", "FAILED", "CANCELLED")) return
            val existingBytes = runCatching {
                if (downloadStorage.isDocumentReference(item.targetDir)) {
                    val staging = downloadStagingFile(context, item)
                    val scrambled = dlsitePlayImagePartFile(staging)
                    when {
                        scrambled.exists() -> scrambled.length()
                        staging.exists() -> staging.length()
                        else -> downloadStorage.size(item.filePath)
                    }
                } else {
                    File(item.filePath.ifBlank { File(item.targetDir, item.fileName).absolutePath }).length()
                }
            }.getOrDefault(0L)
            val updatedAt = System.currentTimeMillis()
            downloadDao.updateItemProgress(
                workId = workId,
                state = DOWNLOAD_STATE_QUEUED,
                downloaded = existingBytes.coerceAtLeast(0L),
                total = item.total,
                speed = 0L,
                updatedAt = updatedAt
            )
        } finally {
            fileLease.close()
        }
    }

    fun retryItem(workId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val item = downloadDao.getItemByWorkId(workId) ?: return@launch
            if (item.state !in setOf(WorkInfo.State.FAILED.name, DOWNLOAD_STATE_IMPORT_FAILED)) return@launch
            resumeItem(workId)
        }
    }

    fun retryFailedInTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val items = downloadDao.getItemsForTask(taskId)
            items.filter { it.state in setOf(WorkInfo.State.FAILED.name, DOWNLOAD_STATE_IMPORT_FAILED) }.forEach { resumeDownloadItem(it.workId) }
            DownloadQueueCoordinator.requestSchedule(context)
        }
    }



    fun pauseTask(taskId: Long) = launchDownloadControl {
        val task = downloadDao.getTaskById(taskId) ?: return@launchDownloadControl
        DownloadBatchOperations.control(task.logicalTaskKey) {
            downloadDao.pauseTaskItems(taskId, System.currentTimeMillis()).forEach { stopDownloadWork(it) }
        }
    }

    fun resumeTask(taskId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val items = downloadDao.getItemsForTask(taskId)
            items.filter { it.state == "PAUSED" }.forEach { item ->
                resumeDownloadItem(item.workId)
            }
            DownloadQueueCoordinator.requestSchedule(context)
        }
    }



    fun pauseAll() = launchDownloadControl {
        DownloadBatchOperations.control {
            downloadDao.getAllActiveOrPausedItems().map { it.taskId }.distinct().forEach { taskId ->
                downloadDao.pauseTaskItems(taskId, System.currentTimeMillis()).forEach { stopDownloadWork(it) }
            }
        }
    }

    fun resumeAll() {
        viewModelScope.launch(Dispatchers.IO) {
            val items = downloadDao.getAllActiveOrPausedItems()
            items.filter { it.state == "PAUSED" }.forEach { item ->
                resumeDownloadItem(item.workId)
            }
            DownloadQueueCoordinator.requestSchedule(context)
        }
    }


    fun cancelTask(taskKey: String) = launchDownloadControl {

        val task = downloadDao.getTaskByKey(taskKey) ?: return@launchDownloadControl

        DownloadBatchOperations.control(task.logicalTaskKey) {
            downloadDao.getItemsForTask(task.id).forEach { item ->
                stopDownloadItem(item.workId, WorkInfo.State.CANCELLED.name)
            }
        }
    }


    fun cancelAll() = launchDownloadControl {

        DownloadBatchOperations.control {
            downloadDao.getAllActiveOrPausedItems().forEach { item ->
                stopDownloadItem(item.workId, WorkInfo.State.CANCELLED.name)
            }
        }
    }

    fun deleteTask(taskId: Long) {
        launchDownloadControl {
            val candidate = downloadDao.getTaskById(taskId) ?: return@launchDownloadControl
            DownloadBatchOperations.control(candidate.logicalTaskKey) {
                deleteDownloadTask(candidate)
            }
        }
    }


    private suspend fun deleteDownloadTask(candidate: DownloadTaskEntity) {
        val taskId = candidate.id
        val deletedTask = AppDatabaseProvider.get(context).withDownloadDeletion(fileScopes, candidate, stopDownload = {
            downloadDao.pauseTaskItems(taskId, System.currentTimeMillis())
            workManager.cancelAllWorkByTag(LibraryWorkspace.name(candidate.taskKey)).result.get()
        }) {
            val task = downloadDao.getTaskById(taskId) ?: return@withDownloadDeletion
            val items = downloadDao.getItemsForTask(taskId)
            if (LibraryWorkspace.owns(Uri.parse(task.rootDir))) {
                try {
                    downloadStorage.deleteNasDownloadDirectory(task.rootDir)
                } catch (failure: IOException) {
                    messageManager.showError(appString(R.string.ui_unable_to_delete_directory_please_check_storage_permissions))
                    return@withDownloadDeletion
                }
            } else if (!deletePathSafely(task.rootDir)) {
                items.forEach { item ->
                    val primary = item.filePath.ifBlank {
                        if (downloadStorage.isDocumentReference(item.targetDir)) ""
                        else File(item.targetDir, item.fileName).absolutePath
                    }
                    deletePathSafely(primary)
                    if (!downloadStorage.isDocumentReference(primary)) {
                        deletePathSafely(dlsitePlayImagePartFile(File(primary)).absolutePath)
                    }
                }
                deletePathSafely(task.rootDir)
            }
            items.forEach { item ->
                if (isDlsiteLosslessArchive(item.fileName)) DownloadArchiveFiles.clear(context, item.id)
                val staging = downloadStagingFile(context, item)
                deletePathSafely(staging.absolutePath)
                deletePathSafely(dlsitePlayImagePartFile(staging).absolutePath)
            }
            AppDatabaseProvider.get(context).withTransaction {
                syncLibraryAfterDownloadRootDeleted(task.rootDir)
                downloadDao.deleteTaskById(taskId)
            }
            messageManager.showInfo(appString(R.string.ui_task_deleted))
        }
        if (!deletedTask) messageManager.showInfo(LocalFileOperationCoordinator.BUSY_MESSAGE)
    }

    fun deleteItem(workId: String) {
        launchDownloadControl {
            val candidate = downloadDao.getItemByWorkId(workId) ?: return@launchDownloadControl
            val candidateTask = downloadDao.getTaskById(candidate.taskId) ?: return@launchDownloadControl
            val deletedItem = AppDatabaseProvider.get(context).withDownloadDeletion(fileScopes, candidateTask, candidate, stopDownload = {
                downloadDao.stopInterruptibleItem(workId, "PAUSED", System.currentTimeMillis())

                runCatching { UUID.fromString(workId) }.getOrNull()?.let { workManager.cancelWorkById(it).result.get() }
            }) {
                val item = downloadDao.getItemByWorkId(workId) ?: return@withDownloadDeletion
                val task = downloadDao.getTaskById(item.taskId)
                val primary = item.filePath.ifBlank {
                    if (downloadStorage.isDocumentReference(item.targetDir)) ""
                    else File(item.targetDir, item.fileName).absolutePath
                }
                val deleted = deletePathSafely(primary)
                if (!downloadStorage.isDocumentReference(primary)) {
                    deletePathSafely(dlsitePlayImagePartFile(File(primary)).absolutePath)
                }
                if (isDlsiteLosslessArchive(item.fileName)) DownloadArchiveFiles.clear(context, item.id)
                val staging = downloadStagingFile(context, item)
                deletePathSafely(staging.absolutePath)
                deletePathSafely(dlsitePlayImagePartFile(staging).absolutePath)
                if (!deleted && !downloadStorage.isDocumentReference(item.targetDir) && item.targetDir.isNotBlank() && item.fileName.isNotBlank()) {
                    deletePathSafely(File(item.targetDir, item.fileName).absolutePath)
                }
                downloadDao.deleteItemByWorkId(workId)
                downloadDao.deleteItemsByFilePath(primary)
                syncLibraryAfterDownloadedFileDeleted(primary, task?.rootDir.orEmpty())
                if (task != null && task.taskKey.isNotBlank()) {
                    runCatching {
                        val finalizeInput = workDataOf(
                            "taskKey" to task.taskKey,
                            "taskTitle" to task.title,
                            "taskSubtitle" to task.subtitle,
                            "taskRootDir" to task.rootDir,
                            "albumRootDir" to task.albumRootDir,
                        )
                        val request = libraryWorkRequest<FinalizeDownloadTaskWorker>()
                            .setInputData(finalizeInput)
                            .addTag("download_finalize")
                            .addTag(LibraryWorkspace.name(task.taskKey))
                            .build()
                        workManager.enqueueUniqueWork(
                            LibraryWorkspace.name("download_finalize_${task.taskKey.hashCode()}"),
                            ExistingWorkPolicy.REPLACE,
                            request
                        )
                    }
                }
                val remaining = downloadDao.countItemsForTask(item.taskId)
                if (remaining == 0) {
                    downloadDao.deleteTaskById(item.taskId)
                }
                DownloadQueueCoordinator.requestSchedule(context)
                messageManager.showInfo(appString(R.string.ui_deleted_file, item.fileName))
            }
            if (!deletedItem) messageManager.showInfo(LocalFileOperationCoordinator.BUSY_MESSAGE)
        }
    }

    fun deleteSubtitleTrack(trackId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            val fileLease = AppDatabaseProvider.get(context).tryBeginFileMutation(fileScopes, fileScopes.tracks(listOf(trackId)), allowSubtitleCancellation = true) ?: run {
                messageManager.showInfo(LocalFileOperationCoordinator.BUSY_MESSAGE)
                return@launch
            }
            try {
                runCatching {
                    val activeItem = AppDatabaseProvider.get(context).subtitleTaskDao().getItemForTrack(trackId)
                    if (activeItem != null) {
                        subtitleTaskRepository.cancelItem(activeItem.id)
                        messageManager.showInfo(appString(R.string.ui_the_corresponding_subtitle_task_has_been_canceled_first))
                        return@launch
                    }
                    trackDao.deleteSubtitlesByUser(listOf(trackId))
                }
                    .onFailure {
                        messageManager.showError(appString(R.string.ui_failed_to_delete_subtitles))
                    }
            } finally {
                fileLease.close()
            }
        }
    }

    fun deleteSubtitleTracks(trackIds: List<Long>) {
        val distinctTrackIds = trackIds.filter { it > 0L }.distinct()
        if (distinctTrackIds.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val fileLease = AppDatabaseProvider.get(context).tryBeginFileMutation(fileScopes, fileScopes.tracks(distinctTrackIds), allowSubtitleCancellation = true) ?: run {
                messageManager.showInfo(LocalFileOperationCoordinator.BUSY_MESSAGE)
                return@launch
            }
            try {
                runCatching {
                    val subtitleTaskDao = AppDatabaseProvider.get(context).subtitleTaskDao()
                    val activeItems = distinctTrackIds.mapNotNull { subtitleTaskDao.getItemForTrack(it) }
                    if (activeItems.isNotEmpty()) {
                        activeItems.forEach { subtitleTaskRepository.cancelItem(it.id) }
                        messageManager.showInfo(appString(R.string.ui_the_corresponding_subtitle_task_has_been_canceled_first))
                        return@launch
                    }
                    trackDao.deleteSubtitlesByUser(distinctTrackIds)
                    messageManager.showInfo(appString(R.string.ui_subtitles_deleted, distinctTrackIds.size))
                }.onFailure {
                    messageManager.showError(appString(R.string.ui_failed_to_delete_subtitles))
                }
            } finally {
                fileLease.close()
            }
        }
    }

    fun retrySubtitleTranslation(trackId: Long, title: String) {
        if (trackId <= 0L) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val handle = subtitleTaskRepository.enqueueTranslation(
                    SubtitleTranslationTarget(
                        trackId = trackId,
                        title = title.ifBlank { appString(R.string.ui_local_subtitles) }
                    )
                )
                messageManager.showInfo(
                    if (handle.reusedExisting) appString(R.string.ui_this_audio_already_has_a_subtitle_task_that) else appString(R.string.ui_joined_the_global_translation_queue)
                )
            }.onFailure { error ->
                showSubtitleActionFailure(error, fallback = appString(R.string.ui_unable_to_re_translate_subtitles))
            }
        }
    }

    /** 手动触发某作品（按 rjCode 定位）的字幕最终润色。 */
    fun polishSubtitleAlbum(rjCode: String) = viewModelScope.launch {
        if (rjCode.isBlank()) return@launch
        val album = withContext(Dispatchers.IO) {
            runCatching { albumDao.getAlbumByWorkIdOnce(rjCode) }.getOrNull()
        }
        if (album == null) {
            messageManager.showWarning(appString(R.string.ui_can_t_find_the_corresponding_work_and_can_f77a32))
            return@launch
        }
        val error = subtitleTaskRepository.requestAlbumPolish(album.id)
        if (error != null) {
            if (SubtitleFailureMessages.isUserActionWarning(error)) {
                messageManager.showWarning(error)
            } else {
                messageManager.showError(error)
            }
        }
    }

    fun pauseSubtitleItem(itemId: String) = viewModelScope.launch { subtitleTaskRepository.pauseItem(itemId) }

    fun resumeSubtitleItem(itemId: String) = viewModelScope.launch { subtitleTaskRepository.resumeItem(itemId) }

    fun cancelSubtitleItem(itemId: String) = viewModelScope.launch { subtitleTaskRepository.cancelItem(itemId) }

    fun retrySubtitleItem(itemId: String) = viewModelScope.launch {
        runCatching { subtitleTaskRepository.retryItem(itemId) }
            .onFailure { error ->
                showSubtitleActionFailure(error, fallback = appString(R.string.ui_unable_to_retry_subtitle_task))
            }
    }

    fun pauseSubtitleTask(taskId: String) = viewModelScope.launch { subtitleTaskRepository.pauseTask(taskId) }

    fun resumeSubtitleTask(taskId: String) = viewModelScope.launch { subtitleTaskRepository.resumeTask(taskId) }

    fun cancelSubtitleTask(taskId: String) = viewModelScope.launch { subtitleTaskRepository.cancelTask(taskId) }

    private fun showSubtitleActionFailure(error: Throwable, fallback: String) {
        val message = error.message?.takeIf { it.isNotBlank() } ?: fallback
        if (SubtitleFailureMessages.isUserActionWarning(message)) {
            messageManager.showWarning(message)
        } else {
            messageManager.showError(message)
        }
    }

    private suspend fun syncLibraryAfterDownloadedFileDeleted(filePath: String, rootDir: String) {
        if (filePath.isBlank()) return
        val db = AppDatabaseProvider.get(context)
        db.withTransaction {
            val trackDao = db.trackDao()
            val trackTagDao = db.trackTagDao()
            val track = trackDao.getTrackByPathOnce(filePath) ?: return@withTransaction
            runCatching { trackDao.deleteSubtitlesForTrack(track.id) }
            runCatching { trackTagDao.deleteTrackTagsByTrackId(track.id) }
            db.deleteLibraryTracks(listOf(track.id))
            reconcileAlbumAfterDownloadChange(db, albumId = track.albumId, deletedRootDir = rootDir)
        }
    }

    private suspend fun syncLibraryAfterDownloadRootDeleted(rootDir: String) {
        if (rootDir.isBlank()) return
        val db = AppDatabaseProvider.get(context)
        db.withTransaction {
            val albumDao = db.albumDao()
            val albumsByDownload = albumDao.getAlbumsByDownloadPathOnce(rootDir).toMutableList()
            val byPath = albumDao.getAlbumByPathOnce(rootDir)
            if (byPath != null && albumsByDownload.none { it.id == byPath.id }) {
                albumsByDownload.add(byPath)
            }
            albumsByDownload.forEach { album ->
                removeDownloadedTracksFromAlbum(db, album.id, rootDir)
                reconcileAlbumAfterDownloadChange(db, albumId = album.id, deletedRootDir = rootDir)
            }
        }
    }

    private suspend fun removeDownloadedTracksFromAlbum(db: com.asmr.player.data.local.db.AppDatabase, albumId: Long, rootDir: String) {
        val trackDao = db.trackDao()
        val trackTagDao = db.trackTagDao()
        val tracks = runCatching { trackDao.getTracksForAlbumOnce(albumId) }.getOrDefault(emptyList())
        val toDelete = tracks.filter { downloadStorage.isSameOrDescendant(it.path, rootDir) }.map { it.id }
        if (toDelete.isEmpty()) return
        runCatching { trackDao.deleteSubtitlesForTracks(toDelete) }
        toDelete.chunked(900).forEach { ids -> trackTagDao.deleteTrackTagsByTrackIds(ids) }
        db.deleteLibraryTracks(toDelete)
    }

    private suspend fun reconcileAlbumAfterDownloadChange(
        db: com.asmr.player.data.local.db.AppDatabase,
        albumId: Long,
        deletedRootDir: String
    ) {
        val albumDao = db.albumDao()
        val trackDao = db.trackDao()
        val tagDao = db.tagDao()
        val albumFtsDao = db.albumFtsDao()

        val album = albumDao.getAlbumById(albumId) ?: return
        val remainingTracks = runCatching { trackDao.getTracksForAlbumOnce(albumId) }.getOrDefault(emptyList())
        val localPath = album.localPath.orEmpty()
        val hasLocal = localPath.isNotBlank()
        val clearedCoverPath = if (
            deletedRootDir.isNotBlank() && downloadStorage.isSameOrDescendant(album.coverPath, deletedRootDir)
        ) "" else album.coverPath
        val clearedManualCoverPath = if (
            deletedRootDir.isNotBlank() && downloadStorage.isSameOrDescendant(album.manualCoverPath, deletedRootDir)
        ) "" else album.manualCoverPath
        val clearedCoverThumbPath = album.coverThumbPath.takeIf {
            clearedCoverPath == album.coverPath && clearedManualCoverPath == album.manualCoverPath
        }.orEmpty()
        val updatedCover = album.copy(
            coverPath = clearedCoverPath,
            manualCoverPath = clearedManualCoverPath,
            coverThumbPath = clearedCoverThumbPath,
        )

        if (remainingTracks.isEmpty()) {
            if (hasLocal) {
                albumDao.updateAlbum(updatedCover.copy(path = localPath, downloadPath = null))
            } else {
                runCatching { trackDao.deleteSubtitlesForAlbum(albumId) }
                runCatching { tagDao.deleteAlbumTagsByAlbumId(albumId) }
                runCatching { albumFtsDao.deleteByAlbumId(albumId) }
                runCatching { db.onlineSavedResourceDao().deleteByAlbumId(albumId) }
                db.deleteLibraryAlbum(album)
            }
            return
        }

        if (album.downloadPath == deletedRootDir) {
            val newPath = if (hasLocal) localPath else album.path
            albumDao.updateAlbum(updatedCover.copy(path = newPath, downloadPath = null))
        } else if (updatedCover != album) {
            albumDao.updateAlbum(updatedCover)
        }
    }

    private fun deletePathSafely(path: String): Boolean {
        if (path.isBlank()) return false
        if (downloadStorage.isDocumentReference(path)) {
            return downloadStorage.delete(path)
        }

        val externalBase = context.getExternalFilesDir(null)
        val allowedRoots = listOfNotNull(
            externalBase,
            context.filesDir,
            context.cacheDir
        )
            .mapNotNull { runCatching { it.canonicalFile }.getOrNull() ?: it.absoluteFile }

        val target = runCatching { File(path).canonicalFile }.getOrNull() ?: File(path).absoluteFile
        val isAllowed = allowedRoots.any { root -> target.path.startsWith(root.path) }
        if (!isAllowed) return false
        if (!target.exists()) return false

        return if (target.isDirectory) {
            runCatching { target.deleteRecursively() }.getOrDefault(false)
        } else {
            runCatching { target.delete() }.getOrDefault(false)
        }
    }

}
