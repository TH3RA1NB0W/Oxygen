package org.oxygen.graphics.render3d

import net.minecraft.util.AxisAlignedBB
import org.lwjgl.opengl.GL11
import kotlin.math.abs

/**
 * Batches 3D line segments by (line width, depth policy) so boxes/polylines with the same width and
 * policy submit in one `GL_LINES` draw call instead of per-box immediate mode.
 * Depth test / blend / texture state is prepared by [WorldRenderer3D]; this class only applies
 * line width + smoothing per bucket.
 */
class LineBatch {

    private class Bucket(val width: Float, val depthTest: Boolean) {
        val mesh = MeshBuilder(GL11.GL_LINES)
        var segments = 0
    }

    private val buckets = ArrayList<Bucket>()

    var totalSegments: Int = 0
        private set

    fun clear() {
        for (b in buckets) {
            b.mesh.clear()
            b.segments = 0
        }
        totalSegments = 0
    }

    private fun bucket(width: Float, depthTest: Boolean): Bucket {
        val w = width.coerceIn(0.5f, 16f)
        for (b in buckets) {
            if (b.depthTest == depthTest && abs(b.width - w) < 0.01f) return b
        }
        val created = Bucket(w, depthTest)
        buckets.add(created)
        return created
    }

    fun line(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        argb: Int,
        width: Float = 1.5f,
        depthTest: Boolean = false
    ) {
        if (argb ushr 24 == 0) return
        val b = bucket(width, depthTest)
        b.mesh.lineSegment(x0, y0, z0, x1, y1, z1, argb)
        b.segments++
        totalSegments++
    }

    /** Adds the 12 edges of an axis-aligned box. */
    fun box(aa: AxisAlignedBB, argb: Int, width: Float = 1.5f, depthTest: Boolean = false) {
        if (argb ushr 24 == 0) return
        val b = bucket(width, depthTest)
        val m = b.mesh
        val x0 = aa.minX.toFloat(); val y0 = aa.minY.toFloat(); val z0 = aa.minZ.toFloat()
        val x1 = aa.maxX.toFloat(); val y1 = aa.maxY.toFloat(); val z1 = aa.maxZ.toFloat()
        m.lineSegment(x0, y0, z0, x1, y0, z0, argb)
        m.lineSegment(x1, y0, z0, x1, y0, z1, argb)
        m.lineSegment(x1, y0, z1, x0, y0, z1, argb)
        m.lineSegment(x0, y0, z1, x0, y0, z0, argb)
        m.lineSegment(x0, y1, z0, x1, y1, z0, argb)
        m.lineSegment(x1, y1, z0, x1, y1, z1, argb)
        m.lineSegment(x1, y1, z1, x0, y1, z1, argb)
        m.lineSegment(x0, y1, z1, x0, y1, z0, argb)
        m.lineSegment(x0, y0, z0, x0, y1, z0, argb)
        m.lineSegment(x1, y0, z0, x1, y1, z0, argb)
        m.lineSegment(x1, y0, z1, x1, y1, z1, argb)
        m.lineSegment(x0, y0, z1, x0, y1, z1, argb)
        b.segments += 12
        totalSegments += 12
    }

    /** Camera-relative flat triplets `[x0,y0,z0,x1,y1,z1,...]` as a connected polyline. */
    fun polyline(points: FloatArray, pointCount: Int, argb: Int, width: Float = 2f, depthTest: Boolean = false) {
        if (pointCount < 2 || argb ushr 24 == 0) return
        val b = bucket(width, depthTest)
        val m = b.mesh
        for (i in 0 until pointCount - 1) {
            val i0 = i * 3
            m.lineSegment(points[i0], points[i0 + 1], points[i0 + 2], points[i0 + 3], points[i0 + 4], points[i0 + 5], argb)
            b.segments++
            totalSegments++
        }
    }

    fun segments(depthTest: Boolean): Int {
        var n = 0
        for (b in buckets) if (b.depthTest == depthTest) n += b.segments
        return n
    }

    /** Draws one depth group; returns the number of GL draw calls issued (one per width bucket). */
    fun drawPass(depthTest: Boolean): Int {
        var calls = 0
        for (b in buckets) {
            if (b.depthTest != depthTest || b.segments == 0) continue
            GL11.glLineWidth(b.width)
            GL11.glEnable(GL11.GL_LINE_SMOOTH)
            b.mesh.draw()
            calls++
        }
        return calls
    }

    /** Deferred-shader variant of [drawPass]: line width/smoothing are applied, [drawMesh] issues the draw. */
    internal fun drawPassWith(depthTest: Boolean, drawMesh: (MeshBuilder, Float) -> Boolean): Int {
        var calls = 0
        for (b in buckets) {
            if (b.depthTest != depthTest || b.segments == 0) continue
            GL11.glLineWidth(b.width)
            GL11.glEnable(GL11.GL_LINE_SMOOTH)
            if (drawMesh(b.mesh, b.width)) calls++
        }
        return calls
    }
}
