package com.asmr.player.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil

internal val LocalPlayerSheetBackdrop = staticCompositionLocalOf<PlayerSheetBackdrop?> { null }

internal class PlayerSheetBackdrop {
    var progress by mutableStateOf<((Float) -> Float)?>(null)
}

// 面板使用独立窗口，只在展开时对底层页面降采样，避免对全尺寸画面逐帧做模糊。
internal fun Modifier.playerSheetBackdrop(backdrop: PlayerSheetBackdrop): Modifier = drawWithCache {
    val progress = backdrop.progress
    if (progress == null) {
        onDrawWithContent { drawContent() }
    } else {
        val source = obtainGraphicsLayer()
        val radius = 16.dp.toPx() / 4f
        val blur = BlurEffect(radius, radius, TileMode.Clamp)
        // 不支持 RenderEffect 的设备通过连续二分采样平滑文字和图像边缘。
        val factors = if (blur.isSupported()) listOf(4) else listOf(2, 4, 8, 16, 32)
        var previous = source
        var previousSize = size
        for (factor in factors) {
            val input = previous
            val sampleSize = IntSize(
                ceil(size.width / factor).toInt(),
                ceil(size.height / factor).toInt()
            )
            val layer = obtainGraphicsLayer()
            layer.compositingStrategy = CompositingStrategy.Offscreen
            if (blur.isSupported()) layer.renderEffect = blur
            layer.record(this@drawWithCache, layoutDirection, sampleSize) {
                scale(size.width / previousSize.width, size.height / previousSize.height, Offset.Zero) {
                    drawLayer(input)
                }
            }
            previous = layer
            previousSize = Size(sampleSize.width.toFloat(), sampleSize.height.toFloat())
        }
        val blurred = previous
        val scaleX = size.width / previousSize.width
        val scaleY = size.height / previousSize.height
        onDrawWithContent {
            val alpha = progress(size.height)
            source.record { this@onDrawWithContent.drawContent() }
            if (alpha < 1f) drawLayer(source)
            if (alpha > 0f) {
                blurred.alpha = alpha
                scale(scaleX, scaleY, Offset.Zero) { drawLayer(blurred) }
            }
        }
    }
}
