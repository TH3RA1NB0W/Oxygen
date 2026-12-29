package org.oxygen.graphics.render3d

import net.minecraft.util.AxisAlignedBB
import org.lwjgl.opengl.GL11

/**
 * Batches filled 3D boxes by depth policy into at most two `GL_QUADS` draw calls per frame.
 * Depth test / blend / texture state is prepared by [WorldRenderer3D].
 */
class BoxBatch {

    private val depthMesh = MeshBuilder(GL11.GL_QUADS)
    private val noDepthMesh = MeshBuilder(GL11.GL_QUADS)
    private var depthBoxes = 0
    private var noDepthBoxes = 0

    val totalBoxes: Int get() = depthBoxes + noDepthBoxes

    fun clear() {
        depthMesh.clear()
        noDepthMesh.clear()
        depthBoxes = 0
        noDepthBoxes = 0
    }

    fun box(aa: AxisAlignedBB, argb: Int, depthTest: Boolean = false) {
        if (argb ushr 24 == 0) return
        val m = if (depthTest) depthMesh else noDepthMesh
        val x0 = aa.minX.toFloat(); val y0 = aa.minY.toFloat(); val z0 = aa.minZ.toFloat()
        val x1 = aa.maxX.toFloat(); val y1 = aa.maxY.toFloat(); val z1 = aa.maxZ.toFloat()
        m.quad(x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, argb) // minZ
        m.quad(x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, argb) // maxZ
        m.quad(x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, argb) // minX
        m.quad(x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, argb) // maxX
        m.quad(x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, argb) // maxY
        m.quad(x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, argb) // minY
        if (depthTest) depthBoxes++ else noDepthBoxes++
    }

    fun boxes(depthTest: Boolean): Int = if (depthTest) depthBoxes else noDepthBoxes

    /** Draws one depth group; returns the number of GL draw calls issued (0 or 1). */
    fun drawPass(depthTest: Boolean): Int {
        if (boxes(depthTest) == 0) return 0
        (if (depthTest) depthMesh else noDepthMesh).draw()
        return 1
    }

    /** Mesh for the deferred shader path, or null when this depth group is empty. */
    internal fun mesh(depthTest: Boolean): MeshBuilder? {
        if (boxes(depthTest) == 0) return null
        return if (depthTest) depthMesh else noDepthMesh
    }
}
