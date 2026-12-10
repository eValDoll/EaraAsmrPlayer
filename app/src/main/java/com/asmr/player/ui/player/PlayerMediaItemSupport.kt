package com.asmr.player.ui.player

import androidx.media3.common.MediaItem
import com.asmr.player.data.lyrics.EXTRA_ALBUM_WORK_ID
import com.asmr.player.util.DlsiteWorkNo

internal data class PlayerAlbumDestination(
    val albumId: Long?,
    val workNo: String?
)

internal fun MediaItem.playerAlbumDestination(): PlayerAlbumDestination? {
    val extras = mediaMetadata.extras ?: return null
    val albumId = extras.getLong("album_id").takeIf { it > 0L }
    val workNo = DlsiteWorkNo.normalizeWorkNo(extras.getString("rj_code").orEmpty())
        .ifBlank { DlsiteWorkNo.normalizeWorkNo(extras.getString(EXTRA_ALBUM_WORK_ID).orEmpty()) }
        .takeIf { it.isNotEmpty() }
    return if (albumId != null || workNo != null) PlayerAlbumDestination(albumId, workNo) else null
}

internal fun MediaItem?.isOnlineMedia(): Boolean {
    val item = this ?: return false
    val uri = item.localConfiguration?.uri?.toString().orEmpty().trim()
    val mediaId = item.mediaId.trim()
    return uri.startsWith("http://", ignoreCase = true) ||
        uri.startsWith("https://", ignoreCase = true) ||
        mediaId.startsWith("http://", ignoreCase = true) ||
        mediaId.startsWith("https://", ignoreCase = true)
}
