package com.asmr.player.data.remote.scraper

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class DlsiteRecommendationApiTest {
    @Test
    fun loadsAllThreeRowsWithTheCurrentApi() = runBlocking {
        val workNo = "RJ01707048"
        val page = "https://www.dlsite.com/maniax/work/=/product_id/$workNo.html?locale=zh_CN".toHttpUrl()
        val recommendations = fetchDlsiteRecommendations(page, productId = workNo, selectedWorkNo = workNo) { url ->
            assertEquals("www.dlsite.com", url.host)
            assertEquals("/api/linkedProductList/maniax", url.encodedPath.substringBeforeLast('/'))
            assertEquals(workNo, url.queryParameter("product_id"))
            assertEquals("work", url.queryParameter("product_type"))
            when (url.pathSegments.last()) {
                "makerProducts" -> """{
                    "data": {
                        "products": [
                            {
                                "product_id": "RJ01741351",
                                "work_name": "社团新作",
                                "image_main": {
                                    "resized_url": "//img.dlsite.jp/resize/RJ01741351_img_main_240x240.jpg",
                                    "original_url": "//img.dlsite.jp/modpub/RJ01741351_img_main.jpg"
                                },
                                "discount": {"discount_rate": 30}
                            },
                            {"product_id": "$workNo"},
                            {"product_id": "RJ01741351"}
                        ],
                        "announce_products": [{"product_id": "RJ01781398", "work_name": "预告作品"}]
                    }
                }"""
                "voiceProducts" -> """{
                    "data": {"products": [{
                        "product_id": "RJ01043101",
                        "work_name": "同一声优的作品",
                        "image_main": {"original_url": "//img.dlsite.jp/modpub/RJ01043101_img_main.jpg"},
                        "discount": null
                    }]}
                }"""
                "interestProducts" -> """{
                    "data": {
                        "products": [{"product_id": "BJ02370869", "work_name": "其他买家购买的作品"}],
                        "recommend_data": {}
                    }
                }"""
                else -> error("Unexpected recommendation endpoint: $url")
            }
        }

        assertEquals(
            listOf(
                DlsiteRecommendedWork(
                    "RJ01741351", "社团新作", "https://img.dlsite.jp/resize/RJ01741351_img_main_240x240.jpg", "30%OFF"
                ),
                DlsiteRecommendedWork("RJ01781398", "预告作品", "")
            ),
            recommendations.circleWorks
        )
        assertEquals(
            listOf(DlsiteRecommendedWork("RJ01043101", "同一声优的作品", "https://img.dlsite.jp/modpub/RJ01043101_img_main.jpg")),
            recommendations.sameVoiceWorks
        )
        assertEquals(
            listOf(DlsiteRecommendedWork("BJ02370869", "其他买家购买的作品", "")),
            recommendations.alsoBoughtWorks
        )
    }

    @Test
    fun loadsRecommendationsForTheParentOfASelectedTranslation() = runBlocking {
        val parent = "RJ01407001"
        val translation = "RJ01407002"
        val page = "https://www.dlsite.com/maniax/work/=/product_id/$parent.html?translation=$translation".toHttpUrl()
        val recommendations = fetchDlsiteRecommendations(page, productId = parent, selectedWorkNo = translation) { url ->
            assertEquals(parent, url.queryParameter("product_id"))
            val recommendedWork = when (url.pathSegments.last()) {
                "makerProducts" -> "RJ01232781"
                "voiceProducts" -> "RJ01144266"
                "interestProducts" -> "RJ01644635"
                else -> error("Unexpected recommendation endpoint: $url")
            }
            """{"data":{"products":[
                {"product_id":"$parent"},
                {"product_id":"$translation"},
                {"product_id":"$recommendedWork"}
            ]}}"""
        }

        assertEquals(listOf("RJ01232781"), recommendations.circleWorks.map { it.rjCode })
        assertEquals(listOf("RJ01144266"), recommendations.sameVoiceWorks.map { it.rjCode })
        assertEquals(listOf("RJ01644635"), recommendations.alsoBoughtWorks.map { it.rjCode })
    }

    @Test
    fun usesTheResolvedPageRouteAndKeepsAvailableRowsAfterFailures() = runBlocking {
        val workNo = "RJ01781398"
        val page = "https://www.dlsite.com/girls/announce/=/product_id/$workNo.html".toHttpUrl()
        val recommendations = fetchDlsiteRecommendations(page, productId = workNo, selectedWorkNo = workNo) { url ->
            assertEquals("/api/linkedProductList/girls", url.encodedPath.substringBeforeLast('/'))
            assertEquals(workNo, url.queryParameter("product_id"))
            assertEquals("announce", url.queryParameter("product_type"))
            when (url.pathSegments.last()) {
                "makerProducts" -> throw IOException("Service unavailable")
                "voiceProducts" -> """{"data":{"products":[{"product_id":"RJ01043101"}]}}"""
                "interestProducts" -> "<html>Service unavailable</html>"
                else -> error("Unexpected recommendation endpoint: $url")
            }
        }

        assertEquals(emptyList<DlsiteRecommendedWork>(), recommendations.circleWorks)
        assertEquals(listOf(DlsiteRecommendedWork("RJ01043101", "RJ01043101", "")), recommendations.sameVoiceWorks)
        assertEquals(emptyList<DlsiteRecommendedWork>(), recommendations.alsoBoughtWorks)
    }
}
