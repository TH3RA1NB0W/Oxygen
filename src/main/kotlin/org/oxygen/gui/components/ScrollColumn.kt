package org.oxygen.gui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import org.oxygen.graphics.compose.Align
import org.oxygen.graphics.compose.Box
import org.oxygen.graphics.compose.Column
import org.oxygen.graphics.compose.Modifier
import org.oxygen.graphics.compose.ScrollState
import org.oxygen.graphics.compose.UiModifier

/**
 * Vertical scroll container for variable-height content. Target offset [ScrollState.value] is driven
 * by wheel input and measured clamping; the content translates by spring-smoothed [ScrollState.displayValue].
 * Includes a breathing draggable scrollbar overlay; when the scrollbar is visible the content is
 * narrowed by [SCROLLBAR_GUTTER] so the thumb never overlaps the cards underneath. [onUserScroll]
 * fires on wheel input (used to close anchored popups before content moves underneath them).
 */
@Composable
fun ScrollColumn(
    scroll: ScrollState,
    modifier: UiModifier = Modifier.None,
    spacing: Float = 0f,
    onUserScroll: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val base = if (modifier.height == null) modifier.height(300f) else modifier
    val viewportHeight = base.height ?: 300f
    val maxScroll = remember { mutableStateOf(0f) }
    val viewW = remember { mutableStateOf(0f) }
    val rawTarget = scroll.value
    val max = maxScroll.value
    scroll.tick(max)
    val effective = scroll.displayValue.coerceIn(-14f, max + 14f)
    val targetClamped = rawTarget.coerceIn(0f, max)

    Box(
        modifier = base.clip(true)
            .scrollableNode { node, notches ->
                onUserScroll?.invoke()
                val contentH = node.children.firstOrNull()?.h ?: 0f
                val limit = (contentH - node.h).coerceAtLeast(0f)
                scroll.scrollBy(notches, limit)
            }
            .onMeasured { node ->
                val contentH = node.children.firstOrNull()?.h ?: 0f
                val limit = (contentH - node.h).coerceAtLeast(0f)
                if (maxScroll.value != limit) maxScroll.value = limit
                if (targetClamped != rawTarget) scroll.value = targetClamped
                if (viewW.value != node.w) viewW.value = node.w
            },
        align = Align.TOP_START
    ) {
        val showBar = max > 0.5f
        val measuredW = viewW.value
        Column(
            modifier = if (showBar && measuredW > 0f) {
                Modifier.width((measuredW - SCROLLBAR_GUTTER).coerceAtLeast(0f)).offset(y = -effective)
            } else {
                Modifier.fillMaxWidth().offset(y = -effective)
            },
            spacing = spacing
        ) {
            content()
        }
        if (max > 0.5f) {
            ScrollBarOverlay(
                scroll = scroll,
                maxScroll = max,
                viewportHeight = viewportHeight,
                modifier = Modifier.offset(x = (viewW.value - 12f).coerceAtLeast(0f))
            )
        }
    }
}
