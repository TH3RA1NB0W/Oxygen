package org.oxygen.graphics.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ComposeNode
import org.oxygen.graphics.render2d.Canvas2D

/**
 * Emits a single retained [Node] and composes its children through the real Compose runtime
 * (ComposeNode + NodeApplier), so recomposition updates only the properties that changed.
 */
@Composable
private fun EmitNode(
    modifier: UiModifier,
    kind: LayoutKind,
    align: Align,
    arrange: Arrange,
    spacing: Float,
    intrinsicWidth: Float,
    intrinsicHeight: Float,
    text: String,
    textSize: Int,
    textColor: Int,
    painter: ((Canvas2D, Node) -> Unit)?,
    content: @Composable () -> Unit
) {
    ComposeNode<Node, NodeApplier>(
        factory = { Node() },
        update = {
            set(modifier) { this.modifier = it }
            set(kind) { this.kind = it }
            set(align) { this.align = it }
            set(arrange) { this.arrange = it }
            set(spacing) { this.spacing = it }
            set(intrinsicWidth) { this.intrinsicWidth = it }
            set(intrinsicHeight) { this.intrinsicHeight = it }
            set(text) { this.text = it }
            set(textSize) { this.textSize = it }
            set(textColor) { this.textColor = it }
            set(painter) { this.painter = it }
        }
    ) {
        content()
    }
}

@Composable
fun Box(
    modifier: UiModifier = Modifier.None,
    align: Align = Align.TOP_START,
    content: @Composable () -> Unit
) {
    EmitNode(modifier, LayoutKind.BOX, align, Arrange.START, 0f, 0f, 0f, "", 20, 0, null, content)
}

@Composable
fun Column(
    modifier: UiModifier = Modifier.None,
    align: Align = Align.TOP_START,
    spacing: Float = 0f,
    content: @Composable () -> Unit
) {
    EmitNode(modifier, LayoutKind.COLUMN, align, Arrange.START, spacing, 0f, 0f, "", 20, 0, null, content)
}

@Composable
fun Row(
    modifier: UiModifier = Modifier.None,
    align: Align = Align.CENTER_START,
    arrange: Arrange = Arrange.START,
    spacing: Float = 0f,
    content: @Composable () -> Unit
) {
    EmitNode(modifier, LayoutKind.ROW, align, arrange, spacing, 0f, 0f, "", 20, 0, null, content)
}

@Composable
fun Spacer(modifier: UiModifier = Modifier.None) {
    EmitNode(modifier, LayoutKind.CANVAS, Align.TOP_START, Arrange.START, 0f, 0f, 0f, "", 20, 0, null) {}
}

@Composable
fun Text(
    text: String,
    size: Int = 20,
    color: Int = 0xFFECECF1.toInt(),
    modifier: UiModifier = Modifier.None
) {
    EmitNode(modifier, LayoutKind.TEXT, Align.TOP_START, Arrange.START, 0f, 0f, 0f, text, size, color, null) {}
}

@Composable
fun Canvas(
    modifier: UiModifier = Modifier.None,
    intrinsicWidth: Float = 0f,
    intrinsicHeight: Float = 0f,
    onPaint: (Canvas2D, Node) -> Unit
) {
    EmitNode(modifier, LayoutKind.CANVAS, Align.TOP_START, Arrange.START, 0f, intrinsicWidth, intrinsicHeight, "", 20, 0, onPaint) {}
}
