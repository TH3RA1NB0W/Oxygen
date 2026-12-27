package org.oxygen.graphics.compose

/** Keyboard input routed to the focused node (typed character, key code and modifier state). */
data class KeyInput(
    val typedChar: Char,
    val keyCode: Int,
    val shift: Boolean,
    val ctrl: Boolean
)

/** Blurred glass backdrop specification (rendered via BackdropBlur before node content). */
data class BackdropSpec(
    val tint: Int,
    val fallback: Int = tint,
    val radius: Float? = null
)

/**
 * Lightweight modifier chain for OxygenUI. Covers the Phase 2/3 needs: size, padding, background,
 * border, click/tap/drag/scroll/focus input, clip, offset and glass backdrop.
 * Note: fields are final values (not additive Compose element layers) — the last padding/size wins.
 */
data class UiModifier(
    val width: Float? = null,
    val height: Float? = null,
    val fillWidth: Boolean = false,
    val fillHeight: Boolean = false,
    val padding: Float = 0f,
    val paddingHorizontal: Float? = null,
    val paddingVertical: Float? = null,
    val background: Int? = null,
    val cornerRadius: Float = 0f,
    val borderColor: Int? = null,
    val borderThickness: Float = 1f,
    val onClick: (() -> Unit)? = null,
    val onTap: ((Node) -> Unit)? = null,
    val onDrag: ((Node) -> Unit)? = null,
    val onScroll: ((Float) -> Unit)? = null,
    val focusable: Boolean = false,
    val onFocusChange: ((Boolean) -> Unit)? = null,
    val onKey: ((Char, Int) -> Boolean)? = null,
    val clip: Boolean = false,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
    val backdrop: BackdropSpec? = null,
    val suppressHover: Boolean = false,
    val tag: String? = null,
    val onScrollNode: ((Node, Float) -> Unit)? = null,
    val onMeasured: ((Node) -> Unit)? = null,
    val onPlaced: ((Node) -> Unit)? = null,
    val onKeyInput: ((KeyInput) -> Boolean)? = null,
    val onDragEnd: (() -> Unit)? = null,
    val alpha: Float = 1f,
    val glass: GlassSpec? = null,
    val inputDisabled: Boolean = false
) {
    fun width(value: Float): UiModifier = copy(width = value)
    fun height(value: Float): UiModifier = copy(height = value)
    fun size(w: Float, h: Float): UiModifier = copy(width = w, height = h)
    fun fillMaxWidth(): UiModifier = copy(fillWidth = true)
    fun fillMaxHeight(): UiModifier = copy(fillHeight = true)
    fun fillMaxSize(): UiModifier = copy(fillWidth = true, fillHeight = true)
    fun padding(all: Float): UiModifier = copy(padding = all)
    fun padding(horizontal: Float = 0f, vertical: Float = 0f): UiModifier =
        copy(padding = 0f, paddingHorizontal = horizontal, paddingVertical = vertical)
    fun background(color: Int, radius: Float = 0f): UiModifier =
        copy(background = color, cornerRadius = radius)
    fun border(color: Int, thickness: Float = 1f): UiModifier =
        copy(borderColor = color, borderThickness = thickness)
    fun cornerRadius(radius: Float): UiModifier = copy(cornerRadius = radius)
    fun clickable(block: () -> Unit): UiModifier = copy(onClick = block)
    fun onTap(block: (Node) -> Unit): UiModifier = copy(onTap = block)
    fun draggable(block: (Node) -> Unit): UiModifier = copy(onDrag = block)
    fun scrollable(block: (Float) -> Unit): UiModifier = copy(onScroll = block)
    fun focusable(enabled: Boolean = true): UiModifier = copy(focusable = enabled)
    fun onFocusChange(block: (Boolean) -> Unit): UiModifier = copy(onFocusChange = block)
    fun onKey(block: (Char, Int) -> Boolean): UiModifier = copy(onKey = block)
    fun onKeyInput(block: (KeyInput) -> Boolean): UiModifier = copy(onKeyInput = block)
    fun onDragEnd(block: () -> Unit): UiModifier = copy(onDragEnd = block)
    fun clip(enabled: Boolean = true): UiModifier = copy(clip = enabled)
    fun offset(x: Float = 0f, y: Float = 0f): UiModifier = copy(offsetX = x, offsetY = y)
    fun backdropBlur(tint: Int, fallback: Int = tint, radius: Float? = null): UiModifier =
        copy(backdrop = BackdropSpec(tint, fallback, radius))
    fun suppressHover(): UiModifier = copy(suppressHover = true)
    fun tag(value: String): UiModifier = copy(tag = value)
    fun scrollableNode(block: (Node, Float) -> Unit): UiModifier = copy(onScrollNode = block)
    fun onMeasured(block: (Node) -> Unit): UiModifier = copy(onMeasured = block)
    /** Invoked after the whole tree finished layout/alignment, so [Node.x]/[Node.y] are final. */
    fun onPlaced(block: (Node) -> Unit): UiModifier = copy(onPlaced = block)
    fun alpha(value: Float): UiModifier = copy(alpha = value.coerceIn(0f, 1f))
    fun glass(spec: GlassSpec?): UiModifier = copy(glass = spec)
    fun disableInput(disabled: Boolean = true): UiModifier = copy(inputDisabled = disabled)

    val padH: Float get() = paddingHorizontal ?: padding
    val padV: Float get() = paddingVertical ?: padding
}

/** Builder entry point mirroring the familiar `Modifier.width(...).padding(...)` shape. */
object Modifier {
    val None: UiModifier = UiModifier()
    fun width(value: Float): UiModifier = UiModifier(width = value)
    fun height(value: Float): UiModifier = UiModifier(height = value)
    fun size(w: Float, h: Float): UiModifier = UiModifier(width = w, height = h)
    fun fillMaxWidth(): UiModifier = UiModifier(fillWidth = true)
    fun fillMaxHeight(): UiModifier = UiModifier(fillHeight = true)
    fun fillMaxSize(): UiModifier = UiModifier(fillWidth = true, fillHeight = true)
    fun padding(all: Float): UiModifier = UiModifier(padding = all)
    fun padding(horizontal: Float = 0f, vertical: Float = 0f): UiModifier =
        UiModifier(paddingHorizontal = horizontal, paddingVertical = vertical)
    fun background(color: Int, radius: Float = 0f): UiModifier =
        UiModifier(background = color, cornerRadius = radius)
    fun border(color: Int, thickness: Float = 1f): UiModifier =
        UiModifier(borderColor = color, borderThickness = thickness)
    fun cornerRadius(radius: Float): UiModifier = UiModifier(cornerRadius = radius)
    fun clickable(block: () -> Unit): UiModifier = UiModifier(onClick = block)
    fun onTap(block: (Node) -> Unit): UiModifier = UiModifier(onTap = block)
    fun draggable(block: (Node) -> Unit): UiModifier = UiModifier(onDrag = block)
    fun scrollable(block: (Float) -> Unit): UiModifier = UiModifier(onScroll = block)
    fun focusable(enabled: Boolean = true): UiModifier = UiModifier(focusable = enabled)
    fun onFocusChange(block: (Boolean) -> Unit): UiModifier = UiModifier(onFocusChange = block)
    fun onKey(block: (Char, Int) -> Boolean): UiModifier = UiModifier(onKey = block)
    fun onKeyInput(block: (KeyInput) -> Boolean): UiModifier = UiModifier(onKeyInput = block)
    fun onDragEnd(block: () -> Unit): UiModifier = UiModifier(onDragEnd = block)
    fun clip(enabled: Boolean = true): UiModifier = UiModifier(clip = enabled)
    fun offset(x: Float = 0f, y: Float = 0f): UiModifier = UiModifier(offsetX = x, offsetY = y)
    fun backdropBlur(tint: Int, fallback: Int = tint, radius: Float? = null): UiModifier =
        UiModifier(backdrop = BackdropSpec(tint, fallback, radius))
    fun tag(value: String): UiModifier = UiModifier(tag = value)
    fun scrollableNode(block: (Node, Float) -> Unit): UiModifier = UiModifier(onScrollNode = block)
    fun onMeasured(block: (Node) -> Unit): UiModifier = UiModifier(onMeasured = block)
    fun onPlaced(block: (Node) -> Unit): UiModifier = UiModifier(onPlaced = block)
    fun alpha(value: Float): UiModifier = UiModifier(alpha = value)
    fun glass(spec: GlassSpec?): UiModifier = UiModifier(glass = spec)
    fun disableInput(disabled: Boolean = true): UiModifier = UiModifier(inputDisabled = disabled)
}
