package org.oxygen.graphics.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Single-line editable text state for `TextField` (in `gui/components`).
 *
 * [value], [caret] and [selectionAnchor] are Compose snapshot states (recomposition follows every
 * edit/caret/selection change). The selection spans [selectionStart]..[selectionEnd]; [hasSelection]
 * is true when caret and anchor differ. Editing operations are selection-aware (typing/backspace/
 * delete replace a selection; [deleteSelection] can be used directly) and clamp to [maxLength].
 */
class TextFieldState(initial: String = "", val maxLength: Int = Int.MAX_VALUE) {

    var value: String by mutableStateOf(sanitize(initial).take(maxLength.coerceAtLeast(0)))
        private set
    var caret: Int by mutableStateOf(value.length)
        private set
    var selectionAnchor: Int by mutableStateOf(value.length)
        private set

    val hasSelection: Boolean get() = caret != selectionAnchor
    val selectionStart: Int get() = minOf(caret, selectionAnchor)
    val selectionEnd: Int get() = maxOf(caret, selectionAnchor)

    /** Replaces the whole text; caret and anchor collapse to the end. */
    fun set(text: String) {
        val next = sanitize(text).take(maxLength.coerceAtLeast(0))
        value = next
        caret = next.length
        selectionAnchor = next.length
    }

    fun clear() = set("")

    fun append(ch: Char) {
        insertText(ch.toString())
    }

    /** Inserts sanitized [raw] at the caret, replacing the current selection, clipped to [maxLength]. */
    fun insertText(raw: String) {
        val incoming = sanitize(raw)
        if (incoming.isEmpty()) return
        val current = value
        val start = selectionStart.coerceIn(0, current.length)
        val end = selectionEnd.coerceIn(start, current.length)
        val room = maxLength - (current.length - (end - start))
        if (room <= 0) {
            deleteSelection()
            return
        }
        val inserted = incoming.take(room)
        val next = current.substring(0, start) + inserted + current.substring(end)
        value = next
        caret = (start + inserted.length).coerceIn(0, next.length)
        selectionAnchor = caret
    }

    fun backspace() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val current = value
        val c = caret.coerceIn(0, current.length)
        if (c <= 0) return
        val cut = if (c >= 2 && current[c - 1].isLowSurrogate() && current[c - 2].isHighSurrogate()) c - 2 else c - 1
        val next = current.removeRange(cut, c)
        value = next
        caret = cut
        selectionAnchor = cut
    }

    fun deleteForward() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val current = value
        val c = caret.coerceIn(0, current.length)
        if (c >= current.length) return
        val cut = if (c + 1 < current.length && current[c + 1].isLowSurrogate()) c + 2 else c + 1
        val next = current.removeRange(c, cut)
        value = next
        caret = c
        selectionAnchor = c
    }

    fun deleteSelection() {
        if (!hasSelection) return
        val current = value
        val start = selectionStart.coerceIn(0, current.length)
        val end = selectionEnd.coerceIn(start, current.length)
        val next = current.removeRange(start, end)
        value = next
        caret = start
        selectionAnchor = start
    }

    fun deleteWordBackward() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val target = wordLeftBoundary(caret)
        if (target >= caret) return
        val next = value.removeRange(target, caret)
        value = next
        caret = target
        selectionAnchor = target
    }

    fun deleteWordForward() {
        if (hasSelection) {
            deleteSelection()
            return
        }
        val target = wordRightBoundary(caret)
        if (target <= caret) return
        val next = value.removeRange(caret, target)
        value = next
        caret = caret.coerceAtMost(next.length)
        selectionAnchor = caret
    }

    /** Places the caret at [index]; [extend] keeps the selection anchor (Shift-click). */
    fun placeCaret(index: Int, extend: Boolean = false) {
        val target = index.coerceIn(0, value.length)
        caret = target
        if (!extend) selectionAnchor = target
    }

    /** Extends/moves selection end (drag) while keeping the anchor set by [placeCaret]. */
    fun extendSelectionTo(index: Int) {
        caret = index.coerceIn(0, value.length)
    }

    fun selectAll() {
        selectionAnchor = 0
        caret = value.length
    }

    fun selectedText(): String? =
        if (hasSelection) value.substring(selectionStart, selectionEnd) else null

    fun moveLeft(shift: Boolean = false, ctrl: Boolean = false) {
        val target = when {
            !shift && hasSelection && !ctrl -> selectionStart
            ctrl -> wordLeftBoundary(if (!shift && hasSelection) selectionStart else caret)
            else -> prevBoundary(caret)
        }
        applyCaretMove(target, shift)
    }

    fun moveRight(shift: Boolean = false, ctrl: Boolean = false) {
        val target = when {
            !shift && hasSelection && !ctrl -> selectionEnd
            ctrl -> wordRightBoundary(if (!shift && hasSelection) selectionEnd else caret)
            else -> nextBoundary(caret)
        }
        applyCaretMove(target, shift)
    }

    fun moveHome(shift: Boolean = false) = applyCaretMove(0, shift)

    fun moveEnd(shift: Boolean = false) = applyCaretMove(value.length, shift)

    private fun applyCaretMove(target: Int, shift: Boolean) {
        val clamped = target.coerceIn(0, value.length)
        caret = clamped
        if (!shift) selectionAnchor = clamped
    }

    private fun prevBoundary(index: Int): Int {
        val current = value
        var i = index.coerceIn(0, current.length)
        if (i <= 0) return 0
        i--
        if (i > 0 && current[i].isLowSurrogate() && current[i - 1].isHighSurrogate()) i--
        return i
    }

    private fun nextBoundary(index: Int): Int {
        val current = value
        var i = index.coerceIn(0, current.length)
        if (i >= current.length) return current.length
        i++
        if (i < current.length && current[i].isLowSurrogate()) i++
        return i
    }

    private fun wordLeftBoundary(index: Int): Int {
        val current = value
        var i = index.coerceIn(0, current.length)
        while (i > 0 && current[i - 1].isWhitespace()) i--
        while (i > 0 && !current[i - 1].isWhitespace()) i--
        return i
    }

    private fun wordRightBoundary(index: Int): Int {
        val current = value
        var i = index.coerceIn(0, current.length)
        while (i < current.length && !current[i].isWhitespace()) i++
        while (i < current.length && current[i].isWhitespace()) i++
        return i
    }

    companion object {
        /** Strips control characters / line breaks so text stays single-line. */
        fun sanitize(raw: String): String {
            if (raw.isEmpty()) return raw
            val builder = StringBuilder(raw.length)
            for (ch in raw) {
                if (ch.code >= 32 && ch != '\u007F' && ch != '\r' && ch != '\n') builder.append(ch)
            }
            return builder.toString()
        }
    }
}
