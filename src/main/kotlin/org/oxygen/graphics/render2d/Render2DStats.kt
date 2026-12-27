package org.oxygen.graphics.render2d

/** Per-frame counters for Renderer2D (debug overlay / F3 / test screens). */
class Render2DStats {
    var drawCalls: Int = 0
        private set
    var quads: Int = 0
        private set
    var vertices: Int = 0
        private set
    var uploadBytes: Long = 0L
        private set
    var textDraws: Int = 0
        private set

    internal fun recordDraw(vertexCount: Int, byteCount: Long) {
        drawCalls++
        vertices += vertexCount
        quads += vertexCount / 6
        uploadBytes += byteCount
    }

    internal fun recordText() {
        drawCalls++
        textDraws++
    }

    fun reset() {
        drawCalls = 0
        quads = 0
        vertices = 0
        uploadBytes = 0L
        textDraws = 0
    }

    fun summary(): String =
        "drawCalls=$drawCalls textDraws=$textDraws quads=$quads vertices=$vertices uploadBytes=$uploadBytes"
}
