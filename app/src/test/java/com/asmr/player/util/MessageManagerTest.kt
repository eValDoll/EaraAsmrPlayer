package com.asmr.player.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageManagerTest : com.asmr.player.LocalizedRobolectricTest() {

    @Test
    fun errors_keepServiceAndDoNotTreatUnrelatedNumbersAsStatusCodes() {
        val manager = MessageManager()
        listOf(
            "DLsite 已购搜索失败：登录状态已失效，请重新登录 DLsite",
            "ASMR One 搜索失败：网络连接失败，请检查网络后重试",
            "Japanese ASMR 搜索失败：访问受限，请检查访问权限",
            "翻译配置保存失败：请输入有效的 HTTP 或 HTTPS API 地址",
            "模型列表认证失败，请检查 API Key",
            "ASMR One search failed: Network connection failed.",
            "扫描失败，共有 1401 项"
        ).forEach {
            manager.showError(it)
            assertEquals(it, manager.messages.replayCache.single().message)
        }
        manager.showError("HTTP 401 Unauthorized")
        assertEquals("请求未通过身份验证", manager.messages.replayCache.single().message)
    }

    @Test
    fun errorFormatter_preservesActionableSubtitleFailureDetails() {
        val oomMessage = "本地转录失败：运行模型时内存不足（OOM），请关闭占用内存的应用后重试。"
        val keyMessage = "DeepSeek API Key 无效或已失效，请前往设置重新配置后重试。"

        assertEquals(oomMessage, AppErrorMessageFormatter.sanitize(oomMessage))
        assertEquals(keyMessage, AppErrorMessageFormatter.sanitize(keyMessage))
    }

    @Test
    fun errorFormatter_preservesAsmrOneMirrorSuggestion() {
        assertEquals(
            ASMR_ONE_SITE_FAILURE_MESSAGE,
            AppErrorMessageFormatter.sanitize(ASMR_ONE_SITE_FAILURE_MESSAGE)
        )
        assertEquals(
            ASMR_ONE_SITE_TEST_FAILURE_MESSAGE,
            AppErrorMessageFormatter.sanitize(ASMR_ONE_SITE_TEST_FAILURE_MESSAGE)
        )
    }

    @Test
    fun tryConsume_allowsEachMessageOnlyOnce() {
        val manager = MessageManager()

        assertTrue(manager.tryConsume(1L))
        assertFalse(manager.tryConsume(1L))
        assertFalse(manager.tryConsume(0L))
        assertTrue(manager.tryConsume(2L))
        assertFalse(manager.tryConsume(2L))
    }
}
