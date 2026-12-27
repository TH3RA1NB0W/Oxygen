package org.oxygen.graphics.render3d

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.util.AxisAlignedBB
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.oxygen.Oxygen
import org.oxygen.graphics.core.GlState
import org.oxygen.graphics.render3d.effects.GlowEspRenderer
import org.oxygen.graphics.render3d.effects.OutlineRenderer

/**
 * Frame-scoped 3D overlay renderer used by [org.oxygen.event.events.Render3DEvent] handlers.
 *
 * At the event point (`EntityRenderer.renderWorldPass` after `disableFog()`) the GL modelview is the
 * camera orientation matrix (rotation + eye offset, no viewer translation), so all submitted vertices
 * are **camera-relative**: `worldPos - RenderManager.viewerPos` (the same space legacy ESP code uses).
 * Submissions are batched ([LineBatch] by width/depth, [BoxBatch] by depth, custom meshes by mode/depth)
 * and flushed once in [endWorld], which captures/restores GL state and leaves the camera matrices in place.
 */
object WorldRenderer3D {

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private val lineBatch = LineBatch()
    private val boxBatch = BoxBatch()
    private data class MeshKey(val mode: Int, val depthTest: Boolean, val lineWidth: Float, val additive: Boolean)
    private class MeshSlot(val mesh: MeshBuilder, val depthTest: Boolean, val lineWidth: Float, val additive: Boolean, val lineMode: Boolean)
    private val meshSlots = LinkedHashMap<MeshKey, MeshSlot>()

    private val mvBuf = BufferUtils.createFloatBuffer(16)
    private val projBuf = BufferUtils.createFloatBuffer(16)
    private val vpBuf = BufferUtils.createIntBuffer(16)

    val stats = Render3DStats()

    var active: Boolean = false
        private set

    var partialTicks: Float = 0f
        private set

    private var flushFailures = 0
    private var inactiveSubmits = 0
    private val widthBuf = BufferUtils.createFloatBuffer(16)

    /** Called right before dispatching `Render3DEvent` while camera MODELVIEW/PROJECTION are bound. */
    @JvmStatic
    fun beginWorld(partialTicks: Float) {
        if (active) endWorld()
        this.partialTicks = partialTicks
        clearBatches()
        stats.reset()
        WorldToScreen.captureCamera()
        captureCameraMatrices()
        active = true
    }

    /** Flushes and restores GL state; called right after all `Render3DEvent` handlers ran. */
    @JvmStatic
    fun endWorld() {
        if (!active) return
        active = false
        try {
            flush()
        } catch (t: Throwable) {
            flushFailures++
            if (flushFailures <= 3) {
                Oxygen.logger.error("[Render3D] flush failed (#$flushFailures)", t)
            }
        } finally {
            clearBatches()
        }
        stats.frames++
    }

    // ---- submission API (camera-relative coordinates) ----

    @JvmStatic
    fun line(
        x0: Float, y0: Float, z0: Float,
        x1: Float, y1: Float, z1: Float,
        argb: Int,
        width: Float = 1.5f,
        depthTest: Boolean = false
    ) {
        if (!active) { inactiveSubmits++; return }
        lineBatch.line(x0, y0, z0, x1, y1, z1, argb, width, depthTest)
    }

    @JvmStatic
    fun polyline(points: FloatArray, pointCount: Int, argb: Int, width: Float = 2f, depthTest: Boolean = false) {
        if (!active) { inactiveSubmits++; return }
        lineBatch.polyline(points, pointCount, argb, width, depthTest)
    }

    @JvmStatic
    fun filledBox(aa: AxisAlignedBB, argb: Int, depthTest: Boolean = false) {
        if (!active) { inactiveSubmits++; return }
        boxBatch.box(aa, argb, depthTest)
    }

    @JvmStatic
    fun outlinedBox(aa: AxisAlignedBB, argb: Int, width: Float = 2f, depthTest: Boolean = false) {
        if (!active) { inactiveSubmits++; return }
        lineBatch.box(aa, argb, width, depthTest)
    }

    @JvmStatic
    fun box(aa: AxisAlignedBB, fillArgb: Int, outlineArgb: Int, width: Float = 2f, depthTest: Boolean = false) {
        if (!active) { inactiveSubmits++; return }
        boxBatch.box(aa, fillArgb, depthTest)
        lineBatch.box(aa, outlineArgb, width, depthTest)
    }

    /**
     * Returns a reusable custom mesh collector (e.g. `GL_QUADS`, `GL_TRIANGLES`, `GL_TRIANGLE_STRIP`,
     * `GL_LINE_LOOP`). [lineWidth] applies to line modes; [additive] selects `SRC_ALPHA, ONE` blending
     * (glow-style overlays) instead of standard alpha blending.
     */
    @JvmStatic
    @JvmOverloads
    fun mesh(
        mode: Int = GL11.GL_QUADS,
        depthTest: Boolean = false,
        lineWidth: Float = 1.5f,
        additive: Boolean = false
    ): MeshBuilder {
        val width = lineWidth.coerceIn(0.5f, 16f)
        val key = MeshKey(mode, depthTest, width, additive)
        var slot = meshSlots[key]
        if (slot == null) {
            val lineMode = mode == GL11.GL_LINES || mode == GL11.GL_LINE_STRIP || mode == GL11.GL_LINE_LOOP
            slot = MeshSlot(MeshBuilder(mode), depthTest, width, additive, lineMode)
            meshSlots[key] = slot
        }
        return slot.mesh
    }

    /**
     * Explicit stencil-outline pass for one entity (outsourced to [OutlineRenderer]); executes
     * immediately like the legacy path and is safe to call inside `Render3DEvent` handlers.
     */
    @JvmStatic
    @JvmOverloads
    fun outlineEntity(
        entity: net.minecraft.entity.Entity,
        partialTicks: Float,
        color: Int,
        lineWidth: Float = OutlineRenderer.DEFAULT_LINE_WIDTH
    ) = OutlineRenderer.outlineEntity(entity, partialTicks, color, lineWidth)

    /**
     * Explicit FBO glow pass for a set of entities (outsourced to [GlowEspRenderer]); returns false
     * when shaders/FBOs are unavailable.
     */
    @JvmStatic
    fun glowEntities(
        entities: List<net.minecraft.entity.Entity>,
        partialTicks: Float,
        rgb: Int,
        radius: Float,
        opacity: Float
    ): Boolean = GlowEspRenderer.renderGlow(entities, partialTicks, rgb, radius, opacity)

    fun failureCount(): Int = flushFailures
    fun droppedSubmissions(): Int = inactiveSubmits

    // ---- internals ----

    private fun captureCameraMatrices() {
        mvBuf.clear(); projBuf.clear(); vpBuf.clear()
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mvBuf)
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, projBuf)
        GL11.glGetInteger(GL11.GL_VIEWPORT, vpBuf)
    }

    private fun applyCameraMatrices() {
        GlStateManager.matrixMode(GL11.GL_PROJECTION)
        projBuf.rewind()
        GL11.glLoadMatrix(projBuf)
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        mvBuf.rewind()
        GL11.glLoadMatrix(mvBuf)
        GL11.glViewport(vpBuf.get(0), vpBuf.get(1), vpBuf.get(2), vpBuf.get(3))
    }

    private fun clearBatches() {
        lineBatch.clear()
        boxBatch.clear()
        for (slot in meshSlots.values) slot.mesh.clear()
    }

    private fun flush() {
        var meshVertices = 0
        var hasMesh = false
        for (slot in meshSlots.values) {
            val n = slot.mesh.vertexCount
            meshVertices += n
            if (n > 0) hasMesh = true
        }
        val boxCount = boxBatch.totalBoxes
        val segCount = lineBatch.totalSegments
        if (boxCount == 0 && segCount == 0 && !hasMesh) return

        val state = GlState.capture()
        val prevLighting = GL11.glIsEnabled(GL11.GL_LIGHTING)
        val prevLineSmooth = GL11.glIsEnabled(GL11.GL_LINE_SMOOTH)
        val prevHint = GL11.glGetInteger(GL11.GL_LINE_SMOOTH_HINT)
        val prevShade = GL11.glGetInteger(GL11.GL_SHADE_MODEL)
        val prevWidth = currentLineWidth()

        stats.boxes = boxCount
        stats.segments = segCount
        stats.meshVertices = meshVertices
        stats.vertices = boxCount * 24 + segCount * 2 + meshVertices
        stats.uploadBytes = stats.vertices.toLong() * MeshBuilder.BYTES_PER_VERTEX

        var calls = 0
        try {
            applyCameraMatrices()
            GlStateManager.disableLighting()
            GlStateManager.disableAlpha()
            GlStateManager.disableTexture2D()
            GlStateManager.disableCull()
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0)
            GlStateManager.depthMask(false)
            GlStateManager.color(1f, 1f, 1f, 1f)
            GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, GL11.GL_NICEST)
            GlStateManager.shadeModel(GL11.GL_SMOOTH)

            // Depth-tested geometry first, through-wall overlays last.
            calls += drawPass(true)
            calls += drawPass(false)
        } finally {
            GL11.glDisable(GL11.GL_LINE_SMOOTH)
            if (prevLineSmooth) GL11.glEnable(GL11.GL_LINE_SMOOTH)
            GL11.glLineWidth(prevWidth)
            GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, prevHint)
            GlStateManager.shadeModel(prevShade)
            if (prevLighting) GlStateManager.enableLighting() else GlStateManager.disableLighting()
            state.restore()
        }
        stats.drawCalls = calls
    }

    private fun drawPass(depthTest: Boolean): Int {
        if (depthTest) GlStateManager.enableDepth() else GlStateManager.disableDepth()
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0)
        var calls = 0
        if (boxBatch.boxes(depthTest) > 0) calls += boxBatch.drawPass(depthTest)
        if (lineBatch.segments(depthTest) > 0) calls += lineBatch.drawPass(depthTest)
        calls += drawMeshes(depthTest, false)
        calls += drawMeshes(depthTest, true)
        return calls
    }

    private fun drawMeshes(depthTest: Boolean, additive: Boolean): Int {
        var calls = 0
        var blendSet = false
        for (slot in meshSlots.values) {
            if (slot.depthTest != depthTest || slot.additive != additive || slot.mesh.isEmpty) continue
            if (!blendSet) {
                if (additive) {
                    GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, 1, 0)
                } else {
                    GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0)
                }
                blendSet = true
            }
            if (slot.lineMode) {
                GL11.glLineWidth(slot.lineWidth)
                GL11.glEnable(GL11.GL_LINE_SMOOTH)
            }
            slot.mesh.draw()
            calls++
        }
        return calls
    }

    private fun currentLineWidth(): Float {
        widthBuf.clear()
        GL11.glGetFloat(GL11.GL_LINE_WIDTH, widthBuf)
        return widthBuf.get(0)
    }
}
