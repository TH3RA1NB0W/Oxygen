package org.oxygen.graphics.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import org.lwjgl.input.Keyboard
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.oxygen.graphics.render2d.Canvas2D

/**
 * Owns a real Compose runtime (Recomposer + Composition + NodeApplier) and a retained [Node] tree.
 * Recompose runs on the caller (render) thread via Dispatchers.Unconfined + BroadcastFrameClock so
 * layout/draw in the same frame always sees the latest composition.
 */
class ComposeHost {

    private val clock = BroadcastFrameClock()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined + clock)
    private val recomposer = Recomposer(scope.coroutineContext)
    private val runner: Job
    private val root: Node = Node().apply {
        kind = LayoutKind.BOX
        align = Align.TOP_START
        modifier = Modifier.size(VirtualCanvas.BASE_WIDTH, VirtualCanvas.BASE_HEIGHT)
    }
    private val applier = NodeApplier(root)
    private var composition: Composition? = null
    private var disposed = false
    private var focusedNode: Node? = null
    private var dragNode: Node? = null
    private val pressedNodes = ArrayList<Node>()

    val isDisposed: Boolean get() = disposed

    var frameCount: Long = 0L
        private set
    var lastRecomposeCount: Long = 0L
        private set
    var totalRecomposeCount: Long = 0L
        private set
    var lastCanvasScale: Float = 1f
        private set

    init {
        runner = scope.launch { recomposer.runRecomposeAndApplyChanges() }
    }

    fun setContent(content: @Composable () -> Unit) {
        if (disposed) return
        val c = Composition(applier, recomposer)
        composition = c
        c.setContent { content() }
    }

    /** Sends pending snapshot notifications and a frame to the recomposer on the calling thread. */
    fun frame(nanoTime: Long) {
        if (disposed) return
        val before = recomposer.changeCount
        Snapshot.sendApplyNotifications()
        clock.sendFrame(nanoTime)
        var guard = 0
        while (recomposer.hasPendingWork && guard < 8) {
            guard++
            clock.sendFrame(nanoTime + guard)
        }
        lastRecomposeCount = recomposer.changeCount - before
        if (lastRecomposeCount > 0L) totalRecomposeCount += lastRecomposeCount
        frameCount++
    }

    fun layout(canvasScale: Float) {
        if (disposed) return
        lastCanvasScale = canvasScale
        NodeLayout.measure(root, canvasScale)
    }

    fun draw(canvas: Canvas2D) {
        if (disposed) return
        NodeLayout.draw(canvas, root)
    }

    // ---------------------------------------------------------------- pointer hit testing

    private fun clearHover(node: Node) {
        node.hovered = false
        for (child in node.children) clearHover(child)
    }

    private fun pathTo(node: Node, x: Float, y: Float, path: MutableList<Node>): Boolean {
        if (node !== root && (node.inputDisabled || !node.contains(x, y))) return false
        path.add(node)
        for (i in node.children.indices.reversed()) {
            val child = node.children[i]
            if (pathTo(child, x, y, path)) return true
        }
        return true
    }

    fun updateHover(vx: Float, vy: Float) {
        clearHover(root)
        if (disposed) return
        val px = vx
        val py = vy
        val path = ArrayList<Node>()
        pathTo(root, px, py, path)
        for (node in path) node.hovered = true
    }


    private fun pathFor(vx: Float, vy: Float): MutableList<Node> {
        val path = ArrayList<Node>()
        pathTo(root, vx, vy, path)
        return path
    }

    private fun updateFocus(path: List<Node>) {
        val target = path.lastOrNull { it.modifier.focusable }
        val old = focusedNode
        if (old === target) return
        old?.modifier?.onFocusChange?.invoke(false)
        focusedNode = target
        target?.modifier?.onFocusChange?.invoke(true)
    }

    /**
     * Handles pointer press at virtual coordinates: updates keyboard focus, starts drag tracking for
     * draggable nodes (Slider), otherwise dispatches click/tap handlers from deepest to root.
     * Returns true when any control consumed the press.
     */
    private fun clearPressed() {
        for (i in pressedNodes.indices) pressedNodes[i].pressed = false
        pressedNodes.clear()
    }

    fun press(vx: Float, vy: Float): Boolean {
        val path = pathFor(vx, vy)
        clearPressed()
        for (n in path) {
            if (n.modifier.onClick != null || n.modifier.onTap != null || n.modifier.onDrag != null) {
                n.pressed = true
                pressedNodes.add(n)
            }
        }
        val focusBefore = focusedNode
        updateFocus(path)
        val handled = focusedNode !== focusBefore

        // Draggable controls capture the pointer for subsequent move/release events.
        val dragTarget = path.lastOrNull { it.modifier.onDrag != null }
        if (dragTarget != null) {
            dragNode = dragTarget
            dragTarget.pointerX = vx
            dragTarget.pointerY = vy
            dragTarget.modifier.onDrag?.invoke(dragTarget)
            return true
        }

        for (i in path.indices.reversed()) {
            val node = path[i]
            val tap = node.modifier.onTap
            if (tap != null) {
                node.pointerX = vx
                node.pointerY = vy
                tap(node)
                return true
            }
            val onClick = node.modifier.onClick
            if (onClick != null) {
                onClick()
                return true
            }
        }
        return handled
    }

    /** Continues an active drag; returns true when a draggable node consumed the move. */
    fun drag(vx: Float, vy: Float): Boolean {
        val target = dragNode ?: return false
        target.pointerX = vx
        target.pointerY = vy
        target.modifier.onDrag?.invoke(target)
        return true
    }

    fun releasePointer() {
        clearPressed()
        val node = dragNode ?: return
        dragNode = null
        runCatching { node.modifier.onDragEnd?.invoke() }
    }

    /**
     * Routes a typed key/charcode to the focused node. Returns true when consumed.
     * Modifier states default to the live LWJGL keyboard (so real Shift/Ctrl work).
     */
    fun dispatchKey(
        typedChar: Char,
        keyCode: Int,
        shift: Boolean = isShiftDown(),
        ctrl: Boolean = isCtrlDown()
    ): Boolean {
        val target = focusedNode ?: return false
        if (keyCode == KEY_ESCAPE) {
            clearFocus()
            return true
        }
        val handler = target.modifier.onKeyInput
        if (handler != null) return handler(KeyInput(typedChar, keyCode, shift, ctrl))
        return target.modifier.onKey?.invoke(typedChar, keyCode) ?: false
    }

    /** Moves keyboard focus to the laid-out node carrying [tag] (used by Ctrl+F search). */
    fun focusNode(tag: String): Boolean {
        val node = findNode(tag) ?: return false
        val old = focusedNode
        if (old === node) return true
        old?.modifier?.onFocusChange?.invoke(false)
        focusedNode = node
        node.modifier.onFocusChange?.invoke(true)
        return true
    }

    fun clearFocus() {
        clearPressed()
        focusedNode?.modifier?.onFocusChange?.invoke(false)
        focusedNode = null
    }

    fun hasFocus(): Boolean = focusedNode != null

    /** Finds the first laid-out node carrying [tag] (see UiModifier.tag). */
    fun findNode(tag: String): Node? = findNode(root, tag)

    private fun findNode(node: Node, tag: String): Node? {
        if (node.tag == tag && node.w > 0f && node.h > 0f) return node
        for (i in node.children.indices.reversed()) {
            val found = findNode(node.children[i], tag)
            if (found != null) return found
        }
        return null
    }

    // ---------------------------------------------------------------- backdrop pass support

    fun backdropNodes(): List<Node> {
        val out = ArrayList<Node>()
        collectBackdrops(root, out)
        return out
    }

    private fun collectBackdrops(node: Node, out: MutableList<Node>) {
        if (node.modifier.backdrop != null && node.w > 0f && node.h > 0f) out.add(node)
        for (child in node.children) collectBackdrops(child, out)
    }

    fun markBackdrop(node: Node, applied: Boolean) {
        node.backdropApplied = applied
    }

    /** Returns true when a scrollable node consumed the wheel delta (in notches). */
    fun scroll(vx: Float, vy: Float, notches: Float): Boolean {
        val path = ArrayList<Node>()
        if (!pathTo(root, vx, vy, path)) return false
        for (i in path.indices.reversed()) {
            val node = path[i]
            val nodeHandler = node.modifier.onScrollNode
            if (nodeHandler != null) {
                nodeHandler(node, notches)
                return true
            }
            val handler = node.modifier.onScroll
            if (handler != null) {
                handler(notches)
                return true
            }
        }
        return false
    }

    companion object {
        private const val KEY_ESCAPE = 1
        private fun isShiftDown(): Boolean =
            Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) || Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)
        private fun isCtrlDown(): Boolean =
            Keyboard.isKeyDown(Keyboard.KEY_LCONTROL) || Keyboard.isKeyDown(Keyboard.KEY_RCONTROL)
    }

    fun dispose() {
        if (disposed) return
        clearPressed()
        disposed = true
        runCatching { composition?.dispose() }
        runCatching { recomposer.cancel() }
        runCatching { runner.cancel() }
        runCatching { scope.cancel() }
        composition = null
    }
}
