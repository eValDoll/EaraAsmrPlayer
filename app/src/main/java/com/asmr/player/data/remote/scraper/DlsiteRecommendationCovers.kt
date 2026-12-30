package com.asmr.player.data.remote.scraper

import com.asmr.player.util.DlsiteWorkNo
import java.net.URI

private val DlsiteResizedMainCoverPathRegex = Regex(
    pattern = """^/resize/(images2/work/.+)_img_main_\d+x\d+\.(?:jpe?g|png|webp)$""",
    option = RegexOption.IGNORE_CASE
)

internal fun dlsiteOriginalCoverUrlForWorkNo(rawWorkNo: String): String {
    val workNo = DlsiteWorkNo.extractWorkNo(rawWorkNo)
    val prefix = workNo.take(2)
    val digits = workNo.drop(2)
    val number = digits.toLongOrNull() ?: return ""
    val category = when (prefix) {
        "RJ" -> "doujin"
        "BJ" -> "books"
        "VJ" -> "professional"
        else -> return ""
    }
    val group = ((number + 999L) / 1000L) * 1000L
    val folder = "$prefix${group.toString().padStart(digits.length, '0')}"
    return "https://img.dlsite.jp/modpub/images2/work/$category/$folder/${workNo}_img_main.jpg"
}

internal fun resolveRecommendedWorkCoverUrl(
    rawWorkNo: String,
    providedCoverUrl: String?
): String {
    return providedCoverUrl?.trim().orEmpty()
        .ifBlank { dlsiteOriginalCoverUrlForWorkNo(rawWorkNo) }
}

internal fun resolveRecommendedWorkHeroCoverUrl(
    rawWorkNo: String,
    providedCoverUrl: String?
): String {
    val provided = providedCoverUrl?.trim().orEmpty()
    if (provided.isBlank()) return dlsiteOriginalCoverUrlForWorkNo(rawWorkNo)

    val normalized = if (provided.startsWith("//")) "https:$provided" else provided
    val uri = runCatching { URI(normalized) }.getOrNull() ?: return normalized
    if (!uri.host.equals("img.dlsite.jp", ignoreCase = true)) return normalized

    val resizedMainCover = DlsiteResizedMainCoverPathRegex
        .matchEntire(uri.path.orEmpty()) ?: return normalized
    return "https://img.dlsite.jp/modpub/${resizedMainCover.groupValues[1]}_img_main.jpg"
}
