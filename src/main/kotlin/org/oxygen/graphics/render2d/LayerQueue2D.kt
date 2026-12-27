package org.oxygen.graphics.render2d

import org.oxygen.graphics.core.RectF

/**
 * Order-preserving command queue grouped by semantic layer then insertion sequence.
 * A screen owns one queue; Canvas2D records into it and Renderer2D submits it in one pass.
 */
class LayerQueue2D {

    class Entry internal constructor(
        val layer: Int,
        val sequence: Long,
        val scissor: RectF?,
        val command: Render2DCommand
    )

    private val entries = ArrayList<Entry>()
    private var sequence = 0L

    var layer: Int = UiLayer.CONTENT
        set(value) {
            field = value.coerceIn(0, 10000)
        }

    val size: Int get() = entries.size
    val isEmpty: Boolean get() = entries.isEmpty()

    fun add(scissor: RectF?, command: Render2DCommand) {
        entries.add(Entry(layer, sequence++, scissor, command))
    }

    /** Returns entries ordered by (layer, sequence) without mutating the queue. */
    fun sortedEntries(): List<Entry> {
        if (entries.size <= 1) return entries.toList()
        return entries.sortedWith(compareBy<Entry> { it.layer }.thenBy { it.sequence })
    }

    fun clear() {
        entries.clear()
    }
}
