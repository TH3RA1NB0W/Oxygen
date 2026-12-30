package org.oxygen.graphics.render3d

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11

/**
 * Camera-space projection captured once per world-render frame (at Render3DEvent time, where the
 * camera MODELVIEW and PROJECTION matrices are live). Projection itself is pure array math with zero
 * per-point JNI/buffer allocations; outputs scaled-logical GUI coordinates.
 *
 * Coordinate spaces:
 * - `projectCameraRel*`: input is camera-relative (worldPos - viewerPos), matching current MODELVIEW.
 * - `projectWorld*`: input is absolute world coordinates; subtracts viewerPos internally.
 * - [out] layout: `out[0]` = scaled x, `out[1]` = scaled y (top-left origin), `out[2]` = depth in 0..1.
 */
object WorldToScreen {

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private val modelViewBuf = BufferUtils.createFloatBuffer(16)
    private val projectionBuf = BufferUtils.createFloatBuffer(16)
    private val viewportBuf = BufferUtils.createIntBuffer(16)

    private val modelView = FloatArray(16)
    private val projection = FloatArray(16)
    private val viewport = IntArray(4)

    var viewerX: Double = 0.0
        private set
    var viewerY: Double = 0.0
        private set
    var viewerZ: Double = 0.0
        private set

    private var displayW = 1f
    private var displayH = 1f
    private var scaledToDisplayX = 1f
    private var scaledToDisplayY = 1f

    @Volatile
    var valid: Boolean = false
        private set

    /** Must be called while camera MODELVIEW/PROJECTION are bound (inside world render pass). */
    fun captureCamera() {
        try {
            modelViewBuf.clear()
            projectionBuf.clear()
            viewportBuf.clear()
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, modelViewBuf)
            GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projectionBuf)
            GL11.glGetInteger(GL11.GL_VIEWPORT, viewportBuf)
            for (i in 0 until 16) {
                modelView[i] = modelViewBuf.get(i)
                projection[i] = projectionBuf.get(i)
            }
            for (i in 0 until 4) viewport[i] = viewportBuf.get(i)

            val rm = mc.renderManager
            viewerX = rm.viewerPosX
            viewerY = rm.viewerPosY
            viewerZ = rm.viewerPosZ
            displayW = mc.displayWidth.coerceAtLeast(1).toFloat()
            displayH = mc.displayHeight.coerceAtLeast(1).toFloat()
            val sr = ScaledResolution(mc)
            scaledToDisplayX = displayW / sr.scaledWidth.coerceAtLeast(1).toFloat()
            scaledToDisplayY = displayH / sr.scaledHeight.coerceAtLeast(1).toFloat()
            valid = true
        } catch (_: Throwable) {
            valid = false
        }
    }

    /** Camera-relative coordinates (already offset by viewer position). Returns false if clipped/behind eye. */
    fun projectCameraRelInto(cx: Double, cy: Double, cz: Double, out: FloatArray): Boolean {
        if (!valid || out.size < 3) return false
        val x = cx.toFloat(); val y = cy.toFloat(); val z = cz.toFloat()
        val ex = modelView[0] * x + modelView[4] * y + modelView[8] * z + modelView[12]
        val ey = modelView[1] * x + modelView[5] * y + modelView[9] * z + modelView[13]
        val ez = modelView[2] * x + modelView[6] * y + modelView[10] * z + modelView[14]
        val ew = modelView[3] * x + modelView[7] * y + modelView[11] * z + modelView[15]

        val clipX = projection[0] * ex + projection[4] * ey + projection[8] * ez + projection[12] * ew
        val clipY = projection[1] * ex + projection[5] * ey + projection[9] * ez + projection[13] * ew
        val clipZ = projection[2] * ex + projection[6] * ey + projection[10] * ez + projection[14] * ew
        val clipW = projection[3] * ex + projection[7] * ey + projection[11] * ez + projection[15] * ew
        if (clipW <= 1e-4f) return false

        val invW = 1f / clipW
        val ndcZ = clipZ * invW
        if (ndcZ < -1f || ndcZ > 1f) return false

        val ndcX = clipX * invW
        val ndcY = clipY * invW
        // Map NDC straight to display pixels so OptiFine's renderWidth/renderHeight dfb viewport
        // (which can be smaller than displayWidth/Height) still yields correct screen coordinates.
        val nx = ndcX * 0.5f + 0.5f
        val ny = ndcY * 0.5f + 0.5f
        val px = nx * displayW
        val pyTopDown = (1f - ny) * displayH

        out[0] = px / scaledToDisplayX
        out[1] = pyTopDown / scaledToDisplayY
        out[2] = ndcZ * 0.5f + 0.5f
        return true
    }

    /** Absolute world coordinates (interpolated by caller). */
    fun projectWorldInto(wx: Double, wy: Double, wz: Double, out: FloatArray): Boolean =
        projectCameraRelInto(wx - viewerX, wy - viewerY, wz - viewerZ, out)


    /** Copies the captured camera modelview matrix (column-major) for post-process shaders. */
    fun copyModelView(out: FloatArray) {
        if (out.size >= 16 && valid) System.arraycopy(modelView, 0, out, 0, 16)
    }

    /** Copies the captured projection matrix (column-major) for post-process shaders. */
    fun copyProjection(out: FloatArray) {
        if (out.size >= 16 && valid) System.arraycopy(projection, 0, out, 0, 16)
    }

    /** Interpolates an entity's position at [partialTicks] and projects its center+offset. */
    fun projectEntityInto(entity: net.minecraft.entity.Entity, partialTicks: Float, yOffset: Double, out: FloatArray): Boolean {
        val wx = entity.lastTickPosX + (entity.posX - entity.lastTickPosX) * partialTicks
        val wy = entity.lastTickPosY + (entity.posY - entity.lastTickPosY) * partialTicks + yOffset
        val wz = entity.lastTickPosZ + (entity.posZ - entity.lastTickPosZ) * partialTicks
        return projectWorldInto(wx, wy, wz, out)
    }

    /** Convenience allocating overload for non-hot code. Returns [xScaled, yScaled, depth] or null. */
    fun projectWorld(wx: Double, wy: Double, wz: Double): FloatArray? {
        val out = FloatArray(3)
        return if (projectWorldInto(wx, wy, wz, out)) out else null
    }
}
