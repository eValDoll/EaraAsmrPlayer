package com.asmr.player.data.remote.download

import android.content.Context
import android.net.Uri
import com.asmr.player.nas.LibraryWorkspace
import com.asmr.player.data.local.db.entities.DownloadItemEntity
import com.asmr.player.util.SubtitleEntry
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

private fun scoreZipEntryNames(names: List<String>): Int {
    if (names.isEmpty()) return Int.MIN_VALUE
    var score = 0
    names.forEach { name ->
        if (name.isBlank()) {
            score -= 100
            return@forEach
        }
        if ('\uFFFD' in name) score -= 500
        if (name.contains('?')) score -= 20
        if (name.any { it.code in 0xE000..0xF8FF }) score -= 50
        if (name.any { it.isLetterOrDigit() }) score += 10
        if (name.any { it.code in 0x3040..0x30FF }) score += 15
        if (name.any { it.code in 0x4E00..0x9FFF }) score += 15
        if (name.any { it in listOf('【', '】', '〜', '～', '・', '「', '」', '（', '）', '！') }) score += 8
        if (name.endsWith("/")) score += 1
    }
    return score
}

private data class ZipCharsetCandidate(
    val charset: Charset?,
    val score: Int
)

private inline fun <T> useBestEffortZipFile(zipFile: File, block: (ZipFile) -> T): T {
    val charsets = listOf(
        null,
        Charsets.UTF_8,
        Charset.forName("MS932"),
        Charset.forName("Shift_JIS"),
        Charset.forName("GB18030"),
        Charset.forName("Big5")
    )

    var best: ZipCharsetCandidate? = null
    var lastError: Throwable? = null

    charsets.forEach { charset ->
        val zip = runCatching {
            if (charset == null) ZipFile(zipFile) else ZipFile(zipFile, charset)
        }.getOrElse {
            lastError = it
            return@forEach
        }
        zip.use { archive ->
            val names = runCatching {
                archive.entries().asSequence().map { it.name }.take(200).toList()
            }.getOrElse {
                lastError = it
                return@use
            }
            val score = scoreZipEntryNames(names)
            if (best == null || score > best!!.score) {
                best = ZipCharsetCandidate(charset = charset, score = score)
            }
        }
    }

    val selectedCharset = best?.charset
    val selectedZip = runCatching {
        if (selectedCharset == null) ZipFile(zipFile) else ZipFile(zipFile, selectedCharset)
    }.getOrElse {
        throw (lastError ?: it)
    }
    selectedZip.use { return block(it) }
}

internal suspend fun finalizeDlsiteLosslessArchiveIfNeeded(
    context: Context,
    rootDir: File,
    items: List<DownloadItemEntity>,
) {
    if (!rootDir.isDirectory) return
    val candidate = items.asSequence()
        .filter { item -> isDlsiteLosslessArchive(item.fileName) }
        .map { item -> item to File(item.filePath.ifBlank { File(item.targetDir, item.fileName).absolutePath }) }
        .firstOrNull { (_, file) -> file.isFile && file.parentFile?.absolutePath == rootDir.absolutePath }
        ?: return

    val (item, source) = candidate
    val canonicalRoot = rootDir.canonicalFile
    useBestEffortZipFile(source) { archive ->
        val entries = archive.storageEntries().filter { file ->
            File(canonicalRoot, file.relativePath).canonicalPath.startsWith(canonicalRoot.path + File.separator)
        }
        DownloadArchiveFiles.track(context, item.id, entries.map(StorageZipEntry::displayEntry)) { progress ->
            entries.forEachIndexed { index, entry ->
                currentCoroutineContext().ensureActive()
                val output = File(canonicalRoot, entry.relativePath).canonicalFile
                if (entry.entry.isDirectory) {
                    output.mkdirs()
                } else {
                    progress.start(index)
                    output.parentFile?.mkdirs()
                    archive.getInputStream(entry.entry).use { input ->
                        FileOutputStream(output).use { input.copyTo(progress.counting(it)) }
                    }
                    progress.completed(index)
                }
            }
        }
    }
    source.delete()
}

private data class StorageZipEntry(val entry: ZipEntry, val segments: List<String>) {
    val relativePath get() = segments.joinToString("/")
    val directory get() = (if (entry.isDirectory) segments else segments.dropLast(1)).joinToString("/")
    val name get() = segments.last()
    val displayEntry get() = DownloadArchiveEntry(relativePath, entry.size.takeUnless { entry.isDirectory })
}

private fun ZipFile.storageEntries(): Collection<StorageZipEntry> = entries().asSequence()
    .mapNotNull { entry ->
        val segments = entry.name.replace('\\', '/').split('/').filter { it.isNotBlank() }
        if (segments.isEmpty() || segments.any { it == "." || it == ".." }) null
        else StorageZipEntry(entry, segments)
    }
    .associateBy(StorageZipEntry::relativePath)
    .values

internal suspend fun publishDlsiteLosslessArchive(
    context: Context,
    itemId: Long,
    stagingArchive: File,
    rootDir: String,
    workId: String,
    storage: DownloadStorageGateway,
    nasEntries: Collection<DownloadStorageEntry>? = null,
) {
    val nas = LibraryWorkspace.owns(Uri.parse(rootDir))
    useBestEffortZipFile(stagingArchive) { archive ->
        val entries = archive.storageEntries().toList()
        if (entries.none { !it.entry.isDirectory }) throw ZipException("The DLsite archive contains no files")

        DownloadArchiveFiles.track(context, itemId, entries.map(StorageZipEntry::displayEntry)) { progress ->
            val fileNames = if (nas && nasEntries == null) {
                entries.filterNot { it.entry.isDirectory }.groupBy(StorageZipEntry::directory)
                    .mapValues { (_, files) -> files.mapTo(mutableSetOf(), StorageZipEntry::name) }
            } else {
                emptyMap()
            }
            val folders = storage.batchFolders(rootDir, fileNames)
            val remoteFiles = nasEntries?.associateBy(DownloadStorageEntry::relativePath)
            val discovered = mutableMapOf<String, Map<String, DownloadStorageGateway.ExistingFile>>()
            val pending = entries.withIndex().filter { (index, file) ->
                val known = remoteFiles?.get(file.relativePath)
                if (file.entry.isDirectory) {
                    known?.isDirectory != true
                } else {
                    val existing = if (nas && remoteFiles == null) {
                        discovered.getOrPut(file.directory) {
                            val parent = folders.resolve(file.directory)
                            folders.existingFiles(parent, fileNames.getValue(file.directory))
                        }[file.name]
                    } else {
                        known?.takeUnless { it.isDirectory }?.let {
                            DownloadStorageGateway.ExistingFile(it.reference, it.sizeBytes)
                        }
                    }
                    val needsUpload = existing == null || existing.size != file.entry.size ||
                        !storage.matchesNasDownload(existing.reference) { archive.getInputStream(file.entry) }
                    if (needsUpload) progress.pending(index) else progress.completed(index)
                    needsUpload
                }
            }
            publishDownloadFiles(rootDir, workId, { pending.sumOf { (_, file) -> if (file.entry.isDirectory) 0L else file.entry.size } }) { copy ->
                for ((index, file) in pending) {
                    val parent = folders.resolve(file.directory)
                    if (file.entry.isDirectory) continue
                    progress.start(index)
                    val reference = if (nas) storage.nasChildReference(parent, file.name)
                        else storage.ensureFile(parent, file.name, downloadMimeType(file.name))
                    storage.write(reference, file.entry.size) { output ->
                        archive.getInputStream(file.entry).use { input -> copy(input, progress.counting(output)) }
                    }
                    progress.completed(index)
                }
            }
        }
    }
}

internal suspend fun readNasDownloadSubtitles(
    entries: List<DownloadStorageEntry>,
    readRemote: (DownloadStorageEntry) -> ByteArray,
    stagingArchive: File?,
): Map<String, List<SubtitleEntry>> {
    if (stagingArchive == null) return parseDownloadedSubtitles(entries, parallelism = 4, readRemote)
    return useBestEffortZipFile(stagingArchive) { archive ->
        val archivedFiles = archive.storageEntries().associateBy(StorageZipEntry::relativePath)
        parseDownloadedSubtitles(entries, parallelism = 4) { subtitle ->
            val entry = archivedFiles[subtitle.relativePath]?.entry
            if (entry != null && !entry.isDirectory && entry.size == subtitle.sizeBytes) {
                archive.getInputStream(entry).use { input -> input.readBytes() }
            } else {
                readRemote(subtitle)
            }
        }
    }
}

internal fun nasLosslessContentsMatch(
    stagingArchive: File,
    remoteFiles: Collection<DownloadStorageEntry>,
): Boolean = useBestEffortZipFile(stagingArchive) { archive ->
    val byPath = remoteFiles.associateBy(DownloadStorageEntry::relativePath)
    archive.storageEntries().all { file ->
        val remote = byPath[file.relativePath]
        remote != null && remote.isDirectory == file.entry.isDirectory &&
            (remote.isDirectory || remote.sizeBytes == file.entry.size)
    }
}

internal suspend fun finalizeDlsiteLosslessArchiveInStorageIfNeeded(
    context: Context,
    rootDir: String,
    items: List<DownloadItemEntity>,
    storage: DownloadStorageGateway,
    nasEntries: Collection<DownloadStorageEntry>?,
): DownloadItemEntity? {
    val archiveItem = items.firstOrNull { item ->
        item.state == DOWNLOAD_STATE_FINALIZING && isDlsiteLosslessArchive(item.fileName) &&
            storage.isDocumentReference(item.filePath)
    } ?: return null
    val stagingArchive = downloadStagingFile(context, archiveItem)
    if (!stagingArchive.isFile) throw java.io.FileNotFoundException(stagingArchive.absolutePath)

    publishDlsiteLosslessArchive(context, archiveItem.id, stagingArchive, rootDir, archiveItem.workId, storage, nasEntries)
    if (nasEntries == null) {
        storage.delete(archiveItem.filePath)
        stagingArchive.delete()
        return null
    }
    return archiveItem
}
