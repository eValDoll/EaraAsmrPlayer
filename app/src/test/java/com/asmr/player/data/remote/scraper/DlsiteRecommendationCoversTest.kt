package com.asmr.player.data.remote.scraper

import org.junit.Assert.assertEquals
import org.junit.Test

class DlsiteRecommendationCoversTest {
    @Test
    fun dlsiteOriginalCoverUrlForWorkNo_buildsPrefixSpecificFullResolutionUrl() {
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/doujin/RJ01500000/RJ01499589_img_main.jpg",
            dlsiteOriginalCoverUrlForWorkNo("rj01499589")
        )
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/books/BJ02371000/BJ02370869_img_main.jpg",
            dlsiteOriginalCoverUrlForWorkNo("BJ02370869")
        )
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/professional/VJ01006000/VJ01005620_img_main.jpg",
            dlsiteOriginalCoverUrlForWorkNo("vj01005620")
        )
        assertEquals("", dlsiteOriginalCoverUrlForWorkNo("invalid"))
    }

    @Test
    fun resolveRecommendedWorkCoverUrl_prefersProvidedCoverAndFallsBackToDerivedUrl() {
        assertEquals(
            "https://api.example.com/recommendation-cover.jpg",
            resolveRecommendedWorkCoverUrl(
                rawWorkNo = "RJ01499589",
                providedCoverUrl = "  https://api.example.com/recommendation-cover.jpg  "
            )
        )
        assertEquals(
            dlsiteOriginalCoverUrlForWorkNo("RJ01499589"),
            resolveRecommendedWorkCoverUrl(
                rawWorkNo = "RJ01499589",
                providedCoverUrl = ""
            )
        )
    }

    @Test
    fun resolveRecommendedWorkHeroCoverUrl_prefersOriginalCoverOverRecommendationThumbnail() {
        assertEquals(
            "https://img.dlsite.jp/modpub/images2/work/doujin/RJ01585000/RJ01584268_img_main.jpg",
            resolveRecommendedWorkHeroCoverUrl(
                rawWorkNo = "RJ01591284",
                providedCoverUrl = "https://img.dlsite.jp/resize/images2/work/doujin/RJ01585000/RJ01584268_img_main_240x240.jpg"
            )
        )
        assertEquals(
            "https://api.example.com/recommendation-cover.jpg",
            resolveRecommendedWorkHeroCoverUrl(
                rawWorkNo = "RJ01499589",
                providedCoverUrl = "https://api.example.com/recommendation-cover.jpg"
            )
        )
        assertEquals(
            dlsiteOriginalCoverUrlForWorkNo("RJ01499589"),
            resolveRecommendedWorkHeroCoverUrl(
                rawWorkNo = "RJ01499589",
                providedCoverUrl = ""
            )
        )
    }
}
