package com.asmr.player.ui.common

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider

internal class ThemedDropdownMenuPositionProvider(
    private val gap: Int,
    private val margin: Int,
    private val horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    private val preferAbove: Boolean = false
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val start = anchorBounds.left +
            horizontalAlignment.align(popupContentSize.width, anchorBounds.width, layoutDirection)
        val below = anchorBounds.bottom + gap
        val above = anchorBounds.top - popupContentSize.height - gap
        val fitsBelow = below + popupContentSize.height <= windowSize.height - margin
        val fitsAbove = above >= margin
        val top = if (fitsBelow && !(preferAbove && fitsAbove)) below else above
        return IntOffset(
            start.coerceIn(margin, (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)),
            top.coerceIn(margin, (windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin)),
        )
    }
}
