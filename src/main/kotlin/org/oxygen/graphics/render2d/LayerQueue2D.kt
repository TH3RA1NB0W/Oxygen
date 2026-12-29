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
    private val sorted = ArrayList<Entry>()
    private val byLayer = Comparator<Entry> { a, b -> a.layer.compareTo(b.layer) }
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

    /**
     * Returns entries ordered by (layer, sequence) without mutating the queue.
     *
     * Reuses an internal buffer (the returned list is only valid until the next call) and skips
     * sorting when insertion order already satisfies the layer ordering (the common single-layer
     * case). Kt's sort is stable and entries are appended in ascending sequence, so sorting by
     * layer alone is equivalent to sorting by (layer, sequence).
     */
    fun sortedEntries(): List<Entry> {
        val count = entries.size
        if (count <= 1) {
            // Copy into the sorted buffer: Canvas2D clears the queue right after this call.
            sorted.clear()
            sorted.addAll(entries)
            return sorted
        }
        var ordered = true
        var prevLayer = entries[0].layer
        for (i in 1 until count) {
            val layer = entries[i].layer
            if (layer < prevLayer) {
                ordered = false
                break
            }
            prevLayer = layer
        }
        sorted.clear()
        sorted.addAll(entries)
        if (!ordered) sorted.sortWith(byLayer)
        return sorted
    }

    fun clear() {
        entries.clear()
    }
}
