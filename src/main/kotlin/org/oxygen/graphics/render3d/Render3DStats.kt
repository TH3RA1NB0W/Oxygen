package org.oxygen.graphics.render3d

/**
 * Per-frame counters for [WorldRenderer3D] (world ESP debug / gates).
 * Reset at [WorldRenderer3D.beginWorld]; filled in at [WorldRenderer3D.endWorld] flush.
 */
class Render3DStats {

    var drawCalls: Int = 0
        internal set
    var boxes: Int = 0
        internal set
    var segments: Int = 0
        internal set
    var meshVertices: Int = 0
        internal set
    var vertices: Int = 0
        internal set
    var uploadBytes: Long = 0L
        internal set
    var frames: Int = 0
        internal set

    internal fun reset() {
        drawCalls = 0
        boxes = 0
        segments = 0
        meshVertices = 0
        vertices = 0
        uploadBytes = 0L
    }

    fun summary(): String =
        "drawCalls=$drawCalls boxes=$boxes segments=$segments meshVertices=$meshVertices vertices=$vertices uploadBytes=$uploadBytes frames=$frames"
}
