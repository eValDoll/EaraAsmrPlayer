package com.asmr.player.data.remote.scraper

import com.asmr.player.util.DlsiteWorkNo
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException

private val recommendationGson = Gson()

internal suspend fun fetchDlsiteRecommendations(
    workPageUrl: HttpUrl,
    productId: String,
    selectedWorkNo: String,
    fetchBody: suspend (HttpUrl) -> String
): DlsiteRecommendations = coroutineScope {
    val (floor, productType) = workPageUrl.pathSegments
    val endpoint = DLSITE_DOMAIN.toHttpUrl().newBuilder()
        .addPathSegments("api/linkedProductList")
        .addPathSegment(floor)
        .addQueryParameter("product_id", productId)
        .addQueryParameter("product_type", productType)
        .build()

    suspend fun fetch(section: String): List<DlsiteRecommendedWork> {
        val url = endpoint.newBuilder().addPathSegment(section).build()
        val products = try {
            recommendationGson.fromJson(fetchBody(url), RecommendationResponse::class.java)?.data
        } catch (_: IOException) {
            null
        } catch (_: JsonParseException) {
            null
        } ?: return emptyList()

        return (products.released.orEmpty() + products.announced.orEmpty())
            .mapNotNull { product ->
                val id = DlsiteWorkNo.normalizeWorkNo(product.id.orEmpty())
                if (id.isEmpty() || id == productId || id == selectedWorkNo) return@mapNotNull null
                val cover = product.image?.thumbnailUrl.orEmpty().ifBlank { product.image?.originalUrl.orEmpty() }
                DlsiteRecommendedWork(
                    rjCode = id,
                    title = product.title.orEmpty().trim().ifBlank { id },
                    coverUrl = if (cover.startsWith("//")) "https:$cover" else cover,
                    ribbon = product.discount?.rate?.takeIf { it > 0 }?.let { "$it%OFF" }
                )
            }
            .distinctBy { it.rjCode }
    }

    val circleWorks = async { fetch("makerProducts") }
    val sameVoiceWorks = async { fetch("voiceProducts") }
    val alsoBoughtWorks = async { fetch("interestProducts") }
    DlsiteRecommendations(circleWorks.await(), sameVoiceWorks.await(), alsoBoughtWorks.await())
}

private class RecommendationResponse(
    val data: RecommendationProducts?
)

private class RecommendationProducts(
    @SerializedName("products") val released: List<RecommendationProduct>?,
    @SerializedName("announce_products") val announced: List<RecommendationProduct>?
)

private class RecommendationProduct(
    @SerializedName("product_id") val id: String?,
    @SerializedName("work_name") val title: String?,
    @SerializedName("image_main") val image: RecommendationImage?,
    val discount: RecommendationDiscount?
)

private class RecommendationImage(
    @SerializedName("resized_url") val thumbnailUrl: String?,
    @SerializedName("original_url") val originalUrl: String?
)

private class RecommendationDiscount(
    @SerializedName("discount_rate") val rate: Int?
)
