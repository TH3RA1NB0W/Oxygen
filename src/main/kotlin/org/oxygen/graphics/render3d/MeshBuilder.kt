package org.oxygen.graphics.render3d

import net.minecraft.client.renderer.Tessellator
import net.minecraft.client.renderer.vertex.DefaultVertexFormats
import org.lwjgl.opengl.GL11

/**
 * Reusable CPU vertex collector for unlit colored primitives (1.8.9 `WorldRenderer` + `POSITION_COLOR`).
 * Vertices accumulate in a flat float array and are uploaded in a single `Tessellator.draw()` per flush.
 * GL state must be prepared by [WorldRenderer3D].
 */
class MeshBuilder(val mode: Int = GL11.GL_LINES) {

    companion object {
        const val STRIDE = 7 // x, y, z, r, g, b, a
        const val BYTES_PER_VERTEX = STRIDE * 4
        private const val INITIAL_VERTICES = 4096
    }

    private var data = FloatArray(INITIAL_VERTICES * STRIDE)
    private var count = 0

    val vertexCount: Int get() = count
    val isEmpty: Boolean get() = count == 0
    val byteCount: Long get() = count.toLong() * BYTES_PER_VERTEX

    /** Backing interleaved vertex array (`x, y, z, r, g, b, a` per vertex), read by [Overlay3DShader]. */
    internal val rawData: FloatArray get() = data

    fun clear() {
        count = 0
    }

    fun vertex(x: Float, y: Float, z: Float, argb: Int) {
        ensureCapacity(1)
        val base = count * STRIDE
        data[base] = x
        data[base + 1] = y
        data[base + 2] = z
        data[base + 3] = ((argb shr 16) and 0xFF) / 255f
        data[base + 4] = ((argb shr 8) and 0xFF) / 255f
        data[base + 5] = (argb and 0xFF) / 255f
        data[base + 6] = ((argb ushr 24) and 0xFF) / 255f
        count++
    }

    fun lineSegment(x0: Float, y0: Float, z0: Float, x1: Float, y1: Float, z1: Float, argb: Int) {
        vertex(x0, y0, z0, argb)
        vertex(x1, y1, z1, argb)
    }

    fun quad(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        x3: Float, y3: Float, z3: Float,
        argb: Int
    ) {
        vertex(x0, y0, z0, argb)
        vertex(x1, y1, z1, argb)
        vertex(x2, y2, z2, argb)
        vertex(x3, y3, z3, argb)
    }

    fun triangle(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        x2: Float, y2: Float, z2: Float,
        argb: Int
    ) {
        vertex(x0, y0, z0, argb)
        vertex(x1, y1, z1, argb)
        vertex(x2, y2, z2, argb)
    }

    private fun ensureCapacity(extraVertices: Int) {
        val needed = (count + extraVertices) * STRIDE
        if (needed > data.size) {
            var newSize = data.size * 2
            while (newSize < needed) newSize *= 2
            data = data.copyOf(newSize)
        }
    }

    private fun channel(value: Float): Int = (value * 255f + 0.5f).toInt().coerceIn(0, 255)

    /** Uploads all accumulated vertices through the 1.8.9 Tessellator in one draw call, then resets. */
    fun draw() {
        if (count == 0) return
        val tessellator = Tessellator.getInstance()
        val wr = tessellator.worldRenderer
        try {
            wr.begin(mode, DefaultVertexFormats.POSITION_COLOR)
            val total = count * STRIDE
            var i = 0
            while (i < total) {
                wr.pos(data[i].toDouble(), data[i + 1].toDouble(), data[i + 2].toDouble())
                    .color(
                        channel(data[i + 3]),
                        channel(data[i + 4]),
                        channel(data[i + 5]),
                        channel(data[i + 6])
                    )
                    .endVertex()
                i += STRIDE
            }
            tessellator.draw()
        } finally {
            count = 0
        }
    }
}
