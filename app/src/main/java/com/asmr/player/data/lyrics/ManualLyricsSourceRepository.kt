package com.asmr.player.data.lyrics

import android.content.Context
import android.net.Uri
import com.asmr.player.data.local.db.dao.ManualLyricsSourceDao
import com.asmr.player.data.local.db.entities.ManualLyricsSourceEntity
import com.asmr.player.util.SubtitleParser
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

private const val MANAGED_LYRICS_DIR_NAME = "manual_lyrics"
private const val MIN_OFFSET_MS = -600_000L
private const val MAX_OFFSET_MS = 600_000L
private val SUPPORTED_LYRICS_EXTENSIONS = setOf("lrc", "srt", "vtt")

@Singleton
class ManualLyricsSourceRepository @Inject constructor(
    private val manualLyricsSourceDao: ManualLyricsSourceDao,
    @ApplicationContext private val context: Context
) {
    suspend fun findBestMatch(target: LyricsTargetContext): ManualLyricsSourceEntity? {
        return manualLyricsSourceDao.getByExactTargetKey(target.exactTargetKey)
            ?: manualLyricsSourceDao.getLatestByFallbackTargetKey(target.fallbackTargetKey)
            ?: manualLyricsSourceDao.getLatestByCanonicalMediaId(target.canonicalMediaId)
    }

    suspend fun upsert(target: LyricsTargetContext, sourceUri: String): ManualLyricsSourceEntity {
        val now = System.currentTimeMillis()
        val trimmed = sourceUri.trim()
        val existing = manualLyricsSourceDao.getByExactTargetKey(target.exactTargetKey)
        val displayName = resolveDisplayName(trimmed)
        val storedUri = if (trimmed.startsWith("content://", ignoreCase = true)) {
            copyContentUriToManagedFile(trimmed, target.exactTargetKey, displayName)
        } else {
            trimmed
        }
        val entity = ManualLyricsSourceEntity(
            id = existing?.id ?: 0L,
            exactTargetKey = target.exactTargetKey,
            fallbackTargetKey = target.fallbackTargetKey,
            canonicalMediaId = target.canonicalMediaId,
            sourceUri = storedUri,
            displayName = displayName,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            offsetMs = 0L
        )
        manualLyricsSourceDao.upsert(entity)
        if (existing != null && existing.sourceUri != storedUri) {
            deleteManagedFileIfOwned(existing.sourceUri)
        }
        return entity
    }

    suspend fun updateOffset(target: LyricsTargetContext, offsetMs: Long): ManualLyricsSourceEntity? {
        val existing = findBestMatch(target) ?: return null
        val clamped = offsetMs.coerceIn(MIN_OFFSET_MS, MAX_OFFSET_MS)
        val now = System.currentTimeMillis()
        manualLyricsSourceDao.updateOffsetById(existing.id, clamped, now)
        return existing.copy(offsetMs = clamped, updatedAt = now)
    }

    suspend fun clear(target: LyricsTargetContext): Boolean {
        val matches = listOfNotNull(
            manualLyricsSourceDao.getByExactTargetKey(target.exactTargetKey),
            manualLyricsSourceDao.getLatestByFallbackTargetKey(target.fallbackTargetKey),
            manualLyricsSourceDao.getLatestByCanonicalMediaId(target.canonicalMediaId)
        ).distinctBy { it.id }
        if (matches.isEmpty()) return false
        matches.forEach { entity ->
            deleteManagedFileIfOwned(entity.sourceUri)
        }
        manualLyricsSourceDao.deleteByExactTargetKey(target.exactTargetKey)
        manualLyricsSourceDao.deleteByFallbackTargetKey(target.fallbackTargetKey)
        manualLyricsSourceDao.deleteByCanonicalMediaId(target.canonicalMediaId)
        return true
    }

    suspend fun clearForAutoLyrics(target: LyricsTargetContext) {
        clear(target)
    }

    private suspend fun copyContentUriToManagedFile(
        sourceUri: String,
        exactTargetKey: String,
        displayName: String
    ): String = withContext(Dispatchers.IO) {
        val uri = Uri.parse(sourceUri)
        val ext = inferSubtitleExtension(displayName, uri)
        if (ext !in SUPPORTED_LYRICS_EXTENSIONS) {
            throw IllegalArgumentException("Unsupported subtitle format: $ext")
        }
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Cannot open subtitle URI")
        if (SubtitleParser.parseBytes(ext, bytes).isEmpty()) {
            throw IllegalArgumentException("No valid subtitle entries found")
        }
        val dir = File(context.filesDir, MANAGED_LYRICS_DIR_NAME).apply { mkdirs() }
        val targetFile = File(dir, "${sha256Hex(exactTargetKey)}.$ext")
        val tmpFile = File(dir, "${targetFile.name}.tmp")
        tmpFile.writeBytes(bytes)
        if (!tmpFile.renameTo(targetFile)) {
            tmpFile.copyTo(targetFile, overwrite = true)
            tmpFile.delete()
        }
        targetFile.absolutePath
    }

    private fun inferSubtitleExtension(displayName: String, uri: Uri): String {
        val fromDisplay = displayName.substringAfterLast('.', "").trim().lowercase()
        if (fromDisplay in SUPPORTED_LYRICS_EXTENSIONS) return fromDisplay
        return uri.lastPathSegment.orEmpty().substringAfterLast('.', "").trim().lowercase()
    }

    private fun deleteManagedFileIfOwned(path: String) {
        if (!isManagedLyricsFile(path)) return
        runCatching { File(path).delete() }
    }

    private fun isManagedLyricsFile(path: String): Boolean {
        val trimmed = path.trim()
        if (trimmed.isBlank()) return false
        val managedDir = runCatching { File(context.filesDir, MANAGED_LYRICS_DIR_NAME).canonicalFile }.getOrNull()
            ?: return false
        val candidateParent = runCatching { File(trimmed).canonicalFile.parentFile }.getOrNull() ?: return false
        return candidateParent == managedDir
    }

    private fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun resolveDisplayName(sourceUri: String): String {
        val trimmed = sourceUri.trim()
        if (trimmed.isBlank()) return ""
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return trimmed.substringAfterLast('/')
        if (uri.scheme.equals("content", ignoreCase = true)) {
            val projection = arrayOf(android.provider.OpenableColumns.DISPLAY_NAME)
            val resolved = runCatching {
                context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            }.getOrNull().orEmpty().trim()
            if (resolved.isNotBlank()) return resolved
        }
        return trimmed.substringAfterLast('/').ifBlank { trimmed }
    }
}
