package com.asmr.player.ui.nav

import com.asmr.player.i18n.appString
import com.asmr.player.R

import com.asmr.player.domain.model.Album
import com.asmr.player.domain.model.CollectionAvailability

/**
 * 轻量内存存储：在列表点击进入专辑详情时，记录列表已知的首屏信息，
 * 供详情页在网络解析完成前先种入标题、作品编号、社团、CV、标签、评分与封面。
 *
 * 这样 hero 可以立即使用调用方提供的封面；当封面 model 与列表一致时，
 * 跨尺寸缓存复用（peekAnySize）仍可命中。推荐缩略图入口应先升级为原图 URL，
 * 避免详情页将低分辨率图片固定为稳定 hero 封面。
 */
object AlbumCoverHintStore {
    private const val MAX_ENTRIES = 64
    private val hints = object : LinkedHashMap<String, AlbumCoverHint>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AlbumCoverHint>): Boolean {
            return size > MAX_ENTRIES
        }
    }
    private val lock = Any()

    fun record(albumId: Long?, rjCode: String?, coverUrl: String?) {
        record(
            albumId = albumId,
            rjCode = rjCode,
            title = null,
            circle = null,
            cv = null,
            tags = emptyList(),
            coverUrl = coverUrl
        )
    }

    fun record(albumId: Long?, rjCode: String?, title: String?, circle: String?, coverUrl: String?) {
        record(
            albumId = albumId,
            rjCode = rjCode,
            title = title,
            circle = circle,
            cv = null,
            tags = emptyList(),
            coverUrl = coverUrl
        )
    }

    fun recordLocalAlbum(album: Album) {
        val rj = album.rjCode.ifBlank { album.workId }.trim().uppercase()
        val hint = AlbumCoverHint(
            title = album.title,
            rjCode = rj,
            circle = album.circle,
            cv = album.cv,
            tags = album.tags,
            tagDetails = album.tagDetails,
            metadataLocale = album.metadataLocale,
            coverUrl = album.coverUrl.takeIf { it.startsWith("http", ignoreCase = true) }.orEmpty(),
            ratingValue = album.ratingValue,
            ratingCount = album.ratingCount,
            releaseDate = album.releaseDate,
            dlCount = album.dlCount,
            priceJpy = album.priceJpy,
            hasAsmrOne = album.hasAsmrOne,
            description = album.description,
            hasResolvedDlsiteInfo = false,
            localAlbum = album
        )
        storeHint(album.id, rj, hint)
    }

    fun record(
        albumId: Long?,
        rjCode: String?,
        title: String?,
        circle: String?,
        cv: String?,
        coverUrl: String?,
        tags: List<String> = emptyList(),
        tagDetails: List<com.asmr.player.domain.model.AlbumTag>? = emptyList(),
        metadataLocale: String? = null,
        ratingValue: Double? = null,
        ratingCount: Int = 0,
        releaseDate: String? = null,
        dlCount: Int = 0,
        priceJpy: Int = 0,
        hasAsmrOne: Boolean = false,
        description: String? = null,
        hasResolvedDlsiteInfo: Boolean = false,
        localAlbum: Album? = null,
        collectionAvailability: CollectionAvailability? = null
    ) {
        val hint = AlbumCoverHint(
            title = title?.trim().orEmpty(),
            rjCode = rjCode?.trim().orEmpty().uppercase(),
            circle = circle?.trim().orEmpty(),
            cv = cv?.trim().orEmpty(),
            tagDetails = tagDetails,
            metadataLocale = metadataLocale,
            tags = tags
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct(),
            coverUrl = coverUrl?.trim().orEmpty().takeIf { it.startsWith("http", ignoreCase = true) }.orEmpty(),
            ratingValue = ratingValue?.takeIf { it > 0.0 },
            ratingCount = ratingCount.coerceAtLeast(0),
            releaseDate = releaseDate?.trim().orEmpty(),
            dlCount = dlCount.coerceAtLeast(0),
            priceJpy = priceJpy.coerceAtLeast(0),
            hasAsmrOne = hasAsmrOne,
            description = description?.trim().orEmpty(),
            hasResolvedDlsiteInfo = hasResolvedDlsiteInfo,
            localAlbum = localAlbum,
            collectionAvailability = collectionAvailability
        )
        if (hint.isBlank()) return
        storeHint(albumId ?: 0L, hint.rjCode, hint)
    }

    private fun storeHint(albumId: Long, rjCode: String, hint: AlbumCoverHint) {
        synchronized(lock) {
            if (rjCode.isNotBlank()) {
                val key = "rj:$rjCode"
                hints[key] = hint
            }
            if (albumId > 0L) {
                val key = "id:$albumId"
                hints[key] = hint
            }
        }
    }

    fun invalidateAlbum(albumId: Long, workNos: List<String>) {
        val workNoKeys = workNos.asSequence()
            .map { it.trim().uppercase() }
            .filter { it.isNotBlank() }
            .map { "rj:$it" }
            .toSet()
        synchronized(lock) {
            hints.entries.removeAll { (key, hint) ->
                key in workNoKeys ||
                    (albumId > 0L && (key == "id:$albumId" || hint.localAlbum?.id == albumId))
            }
        }
    }

    fun peek(albumId: Long?, rjCode: String?): String? {
        return peekHint(albumId, rjCode)?.coverUrl
    }

    fun peekHint(albumId: Long?, rjCode: String?): AlbumCoverHint? {
        val rj = rjCode?.trim().orEmpty().uppercase()
        val id = albumId ?: 0L
        synchronized(lock) {
            if (rj.isNotBlank()) hints["rj:$rj"]?.let { return it }
            if (id > 0L) hints["id:$id"]?.let { return it }
        }
        return null
    }

}

data class AlbumCoverHint(
    val title: String,
    val rjCode: String,
    val circle: String,
    val cv: String,
    val tags: List<String>,
    val tagDetails: List<com.asmr.player.domain.model.AlbumTag>? = emptyList(),
    val metadataLocale: String? = null,
    val coverUrl: String,
    val ratingValue: Double?,
    val ratingCount: Int,
    val releaseDate: String,
    val dlCount: Int,
    val priceJpy: Int,
    val hasAsmrOne: Boolean,
    val description: String,
    val hasResolvedDlsiteInfo: Boolean,
    val localAlbum: Album?,
    val collectionAvailability: CollectionAvailability? = null
) {
    fun isBlank(): Boolean {
        return title.isBlank() &&
            rjCode.isBlank() &&
            circle.isBlank() &&
            cv.isBlank() &&
            tags.isEmpty() &&
            coverUrl.isBlank() &&
            ratingValue == null &&
            ratingCount <= 0 &&
            releaseDate.isBlank() &&
            dlCount <= 0 &&
            priceJpy <= 0 &&
            !hasAsmrOne &&
            description.isBlank() &&
            localAlbum == null
    }
}

internal fun albumFromCoverHint(rj: String, hint: AlbumCoverHint?): Album {
    hint?.localAlbum?.let { return it }
    val normalizedRj = rj.ifBlank { hint?.rjCode.orEmpty() }
    return Album(
        title = hint?.title?.ifBlank { normalizedRj }.orEmpty().ifBlank { appString(R.string.ui_album) },
        path = "",
        workId = normalizedRj,
        rjCode = normalizedRj,
        circle = hint?.circle.orEmpty(),
        cv = hint?.cv.orEmpty(),
        tags = hint?.tags.orEmpty(),
        tagDetails = hint?.tagDetails,
        metadataLocale = hint?.metadataLocale,
        coverUrl = hint?.coverUrl.orEmpty(),
        ratingValue = hint?.ratingValue,
        ratingCount = hint?.ratingCount ?: 0,
        releaseDate = hint?.releaseDate.orEmpty(),
        dlCount = hint?.dlCount ?: 0,
        priceJpy = hint?.priceJpy ?: 0,
        hasAsmrOne = hint?.hasAsmrOne == true,
        description = hint?.description.orEmpty()
    )
}
