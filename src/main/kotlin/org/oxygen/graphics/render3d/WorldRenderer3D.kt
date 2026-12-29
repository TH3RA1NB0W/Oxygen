package org.oxygen.graphics.render3d

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.entity.Entity
import net.minecraft.util.AxisAlignedBB
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.oxygen.Oxygen
import org.oxygen.graphics.compat.OptifineShaders
import org.oxygen.graphics.core.GlState
import org.oxygen.graphics.render3d.effects.GlowEspRenderer
import org.oxygen.graphics.render3d.effects.OutlineRenderer
import org.oxygen.graphics.shaders.GlShader

/**
 * Frame-scoped 3D overlay renderer used by [org.oxygen.event.events.Render3DEvent] handlers.
 *
 * At the event point (`EntityRenderer.renderWorldPass` after `disableFog()`) the GL modelview is the
 * camera orientation matrix (rotation + eye offset, no viewer translation), so all submitted vertices
 * are **camera-relative**: `worldPos - RenderManager.viewerPos` (the same space legacy ESP code uses).
 * Submissions are batched ([LineBatch] by width/depth, [BoxBatch] by depth, custom meshes by mode/depth)
 * and flushed once in [endWorld], which captures/restores GL state and leaves the camera matrices in place.
 *
 * OptiFine shaderpacks: at that point the gbuffers pass owns the FBO/program, so the batches are kept
 * and [flushDeferred] draws them right after `Shaders.endRender()` on the final framebuffer through
 * our own VBO + GLSL 120 program with depth testing disabled (plan A1: always visible through terrain).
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

    /** True while collecting a frame whose flush must wait for OptiFine's post-shader pass. */
    private var deferFrame = false
    /** True when [endWorld] deferred this frame's data and [flushDeferred] has not run yet. */
    private var pendingDeferred = false

    private sealed class DeferredEffect {
        class Outline(val entity: Entity, val partialTicks: Float, val color: Int, val lineWidth: Float) : DeferredEffect()
        class Glow(
            val entities: List<Entity>,
            val partialTicks: Float,
            val rgb: Int,
            val radius: Float,
            val opacity: Float
        ) : DeferredEffect()
    }

    /** Stencil-outline body (e.g. a chest model) queued from tile-entity render with its own matrices. */
    private class PendingModelOutline(
        val color: Int,
        val lineWidth: Float,
        val keepTexture: Boolean,
        val body: Runnable,
        val modelView: java.nio.FloatBuffer,
        val projection: java.nio.FloatBuffer
    )

    /** Model silhouette body queued for the [GlowEspRenderer] mask (e.g. glowing chests). */
    private class PendingModelGlow(
        val body: Runnable,
        val modelView: java.nio.FloatBuffer,
        val projection: java.nio.FloatBuffer,
        val rgb: Int,
        val radius: Float,
        val opacity: Float
    )

    private val deferredEffects = ArrayList<DeferredEffect>()
    private val pendingModelOutlines = ArrayList<PendingModelOutline>()
    private val pendingModelGlows = ArrayList<PendingModelGlow>()
    private val loggedGlErrors = HashSet<Int>()

    private const val MAX_PENDING_MODEL_ITEMS = 256

    /** Called right before dispatching `Render3DEvent` while camera MODELVIEW/PROJECTION are bound. */
    @JvmStatic
    fun beginWorld(partialTicks: Float) {
        if (active) endWorld()
        if (pendingDeferred) {
            // Previous deferred frame never reached its post-shader flush; drop instead of drawing stale geometry.
            pendingDeferred = false
            pendingModelOutlines.clear()
            pendingModelGlows.clear()
        }
        this.partialTicks = partialTicks
        clearBatches()
        stats.reset()
        WorldToScreen.captureCamera()
        captureCameraMatrices()
        deferFrame = OptifineShaders.isActive()
        active = true
    }

    /** Flushes and restores GL state; called right after all `Render3DEvent` handlers ran. */
    @JvmStatic
    fun endWorld() {
        if (!active) return
        active = false
        stats.frames++
        if (deferFrame) {
            deferFrame = false
            pendingDeferred = true
            return
        }
        try {
            flush()
            flushModelGlows()
        } catch (t: Throwable) {
            flushFailures++
            if (flushFailures <= 3) {
                Oxygen.logger.error("[Render3D] flush failed (#$flushFailures)", t)
            }
        } finally {
            clearBatches()
            pendingModelOutlines.clear()
            pendingModelGlows.clear()
        }
    }

    /**
     * Deferred flush for OptiFine shaderpacks. Must run after `Shaders.endRender()` (main framebuffer,
     * shaderpack finished); safe to call unconditionally every frame because it is a no-op when no
     * frame is pending. Depth testing is disabled for the whole pass (plan A1).
     */
    @JvmStatic
    fun flushDeferred() {
        if (!pendingDeferred && pendingModelOutlines.isEmpty() && pendingModelGlows.isEmpty()) return
        pendingDeferred = false
        try {
            flushDeferredInternal()
        } catch (t: Throwable) {
            flushFailures++
            if (flushFailures <= 3) {
                Oxygen.logger.error("[Render3D] deferred flush failed (#$flushFailures)", t)
            }
        } finally {
            clearBatches()
            pendingModelOutlines.clear()
            pendingModelGlows.clear()
            drainDeferredGlErrors()
        }
    }

    /** Consumes errors produced by the deferred pass so OptiFine's own checkGLError does not blame later passes. */
    private fun drainDeferredGlErrors() {
        var guard = 0
        while (guard++ < 8) {
            val err = GL11.glGetError()
            if (err == GL11.GL_NO_ERROR) break
            if (loggedGlErrors.add(err)) {
                Oxygen.logger.warn("[Render3D] deferred pass GL error 0x${Integer.toHexString(err)}")
            }
        }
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
     * immediately when no shaderpack is active. Under OptiFine shaderpacks it is queued and run in
     * [flushDeferred] after the final composite so it is not mangled by the gbuffers programs.
     */
    @JvmStatic
    @JvmOverloads
    fun outlineEntity(
        entity: Entity,
        partialTicks: Float,
        color: Int,
        lineWidth: Float = OutlineRenderer.DEFAULT_LINE_WIDTH
    ) {
        if (active && deferFrame) {
            deferredEffects.add(DeferredEffect.Outline(entity, partialTicks, color, lineWidth))
            return
        }
        OutlineRenderer.outlineEntity(entity, partialTicks, color, lineWidth)
    }

    /**
     * Explicit FBO glow pass for a set of entities (outsourced to [GlowEspRenderer]); returns false
     * when shaders/FBOs are unavailable. Queued for [flushDeferred] under OptiFine shaderpacks.
     */
    @JvmStatic
    fun glowEntities(
        entities: List<Entity>,
        partialTicks: Float,
        rgb: Int,
        radius: Float,
        opacity: Float
    ): Boolean {
        if (active && deferFrame) {
            if (entities.isEmpty()) return false
            deferredEffects.add(DeferredEffect.Glow(ArrayList(entities), partialTicks, rgb, radius, opacity))
            return true
        }
        return GlowEspRenderer.renderGlow(entities, partialTicks, rgb, radius, opacity)
    }

    /**
     * Stencil outline around an arbitrary model body (tile-entity models such as chests). Under
     * OptiFine shaderpacks the call is queued with the current matrices and drawn in [flushDeferred]
     * after the shaderpack's final composite; it is skipped entirely during the shadow pass so it can
     * never touch the shadow FBO. Without shaders it runs immediately.
     */
    @JvmStatic
    @JvmOverloads
    fun outlineModel(
        color: Int,
        lineWidth: Float = OutlineRenderer.DEFAULT_LINE_WIDTH,
        keepTexture: Boolean = false,
        body: Runnable
    ) {
        if (OptifineShaders.isShadowPass()) return
        if (OptifineShaders.isActive()) {
            if (pendingModelOutlines.size >= MAX_PENDING_MODEL_ITEMS) return
            val mv = BufferUtils.createFloatBuffer(16)
            val proj = BufferUtils.createFloatBuffer(16)
            GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mv)
            GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, proj)
            mv.rewind()
            proj.rewind()
            pendingModelOutlines.add(PendingModelOutline(color, lineWidth, keepTexture, body, mv, proj))
            return
        }
        OutlineRenderer.outline(color, lineWidth, keepTexture, body)
    }

    /**
     * Queues a model silhouette (e.g. `ModelChest::renderAll`) for [GlowEspRenderer] with its current
     * matrices. Flushed in [endWorld] (no shaders) or [flushDeferred] (OptiFine shaderpacks); skipped
     * during the shadow pass. Submissions with identical (rgb, radius, opacity) share one glow composite.
     */
    @JvmStatic
    fun glowModel(rgb: Int, radius: Float, opacity: Float, body: Runnable) {
        if (OptifineShaders.isShadowPass()) return
        if (pendingModelGlows.size >= MAX_PENDING_MODEL_ITEMS) return
        val mv = BufferUtils.createFloatBuffer(16)
        val proj = BufferUtils.createFloatBuffer(16)
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, mv)
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, proj)
        mv.rewind()
        proj.rewind()
        pendingModelGlows.add(PendingModelGlow(body, mv, proj, rgb, radius.coerceIn(1f, 32f), opacity.coerceIn(0f, 1f)))
    }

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
        GlStateManager.loadIdentity()
        projBuf.rewind()
        GlStateManager.multMatrix(projBuf)
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        GlStateManager.loadIdentity()
        mvBuf.rewind()
        GlStateManager.multMatrix(mvBuf)
        GL11.glViewport(vpBuf.get(0), vpBuf.get(1), vpBuf.get(2), vpBuf.get(3))
    }

    private fun clearBatches() {
        lineBatch.clear()
        boxBatch.clear()
        for (slot in meshSlots.values) slot.mesh.clear()
        deferredEffects.clear()
    }

    private fun meshVertexCount(): Int {
        var total = 0
        for (slot in meshSlots.values) total += slot.mesh.vertexCount
        return total
    }

    private fun hasAnyMesh(): Boolean {
        for (slot in meshSlots.values) if (!slot.mesh.isEmpty) return true
        return false
    }

    private fun fillStats() {
        val boxCount = boxBatch.totalBoxes
        val segCount = lineBatch.totalSegments
        val meshVertices = meshVertexCount()
        stats.boxes = boxCount
        stats.segments = segCount
        stats.meshVertices = meshVertices
        stats.vertices = boxCount * 24 + segCount * 2 + meshVertices
        stats.uploadBytes = stats.vertices.toLong() * MeshBuilder.BYTES_PER_VERTEX
    }

    private fun flushDeferredInternal() {
        val hasBatches = boxBatch.totalBoxes > 0 || lineBatch.totalSegments > 0 || hasAnyMesh()
        val hasEffects = deferredEffects.isNotEmpty() || pendingModelOutlines.isNotEmpty() || pendingModelGlows.isNotEmpty()
        if (!hasBatches && !hasEffects) return
        if (hasBatches) {
            if (Overlay3DShader.ensureLoaded()) {
                fillStats()
                stats.drawCalls = drawDeferredBatches()
            } else {
                // GL 2.1 shaders unavailable: keep the fixed-function path after endRender.
                flush()
            }
        }
        if (hasEffects) {
            // Entity/mask effects render vanilla models with the fixed-function matrices, but the deferred
            // pass runs after Shaders.endRender() where those matrices are no longer the camera transform.
            withCameraMatrices {
                for (effect in deferredEffects) {
                    when (effect) {
                        is DeferredEffect.Outline ->
                            OutlineRenderer.outlineEntity(effect.entity, effect.partialTicks, effect.color, effect.lineWidth)
                        is DeferredEffect.Glow ->
                            GlowEspRenderer.renderGlow(
                                effect.entities, effect.partialTicks, effect.rgb, effect.radius, effect.opacity
                            )
                    }
                }
            }
        }
        if (pendingModelGlows.isNotEmpty()) {
            flushModelGlows()
        }
        if (pendingModelOutlines.isNotEmpty()) {
            for (op in pendingModelOutlines) {
                drawModelOutline(op)
            }
        }
    }

    private fun flushModelGlows() {
        if (pendingModelGlows.isEmpty()) return
        val groups = LinkedHashMap<Triple<Int, Float, Float>, ArrayList<GlowEspRenderer.MaskSource>>()
        for (item in pendingModelGlows) {
            val key = Triple(item.rgb, item.radius, item.opacity)
            groups.getOrPut(key) { ArrayList() }.add(
                GlowEspRenderer.MaskSource(item.body, item.modelView, item.projection)
            )
        }
        for ((key, sources) in groups) {
            GlowEspRenderer.renderGlowModels(sources, key.first, key.second, key.third)
        }
    }

    /** Runs [block] with the camera PROJECTION/MODELVIEW matrices captured in [beginWorld], then restores them. */
    private inline fun withCameraMatrices(block: () -> Unit) {
        val prevMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE)
        try {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.pushMatrix()
            GlStateManager.loadIdentity()
            projBuf.position(0)
            GlStateManager.multMatrix(projBuf)
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.pushMatrix()
            GlStateManager.loadIdentity()
            mvBuf.position(0)
            GlStateManager.multMatrix(mvBuf)
            block()
        } finally {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(prevMode)
        }
    }

    private fun drawModelOutline(op: PendingModelOutline) {
        val prevMode = GL11.glGetInteger(GL11.GL_MATRIX_MODE)
        try {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.pushMatrix()
            GlStateManager.loadIdentity()
            op.projection.position(0)
            GlStateManager.multMatrix(op.projection)
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.pushMatrix()
            GlStateManager.loadIdentity()
            op.modelView.position(0)
            GlStateManager.multMatrix(op.modelView)
            OutlineRenderer.outline(op.color, op.lineWidth, op.keepTexture, op.body)
        } finally {
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(prevMode)
        }
    }

    private fun drawDeferredBatches(): Int {
        val state = GlState.capture()
        val prevLighting = GL11.glIsEnabled(GL11.GL_LIGHTING)
        val prevLineSmooth = GL11.glIsEnabled(GL11.GL_LINE_SMOOTH)
        val prevHint = GL11.glGetInteger(GL11.GL_LINE_SMOOTH_HINT)
        val prevShade = GL11.glGetInteger(GL11.GL_SHADE_MODEL)
        val prevWidth = currentLineWidth()
        val prevArrayBuffer = getInt(GL15.GL_ARRAY_BUFFER_BINDING)
        var calls = 0
        val shader = Overlay3DShader.begin(projBuf, mvBuf)
        try {
            if (shader == null) return 0
            GlStateManager.disableLighting()
            GlStateManager.disableAlpha()
            GlStateManager.disableTexture2D()
            GlStateManager.disableCull()
            GlStateManager.enableBlend()
            GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0)
            GlStateManager.depthMask(false)
            GlStateManager.color(1f, 1f, 1f, 1f)
            // Plan A1: depth testing stays off for the whole deferred pass.
            GlStateManager.disableDepth()
            GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, GL11.GL_NICEST)
            GlStateManager.shadeModel(GL11.GL_SMOOTH)

            calls += drawDeferredPass(true, shader)
            calls += drawDeferredPass(false, shader)
        } finally {
            Overlay3DShader.end(prevArrayBuffer)
            GL11.glDisable(GL11.GL_LINE_SMOOTH)
            if (prevLineSmooth) GL11.glEnable(GL11.GL_LINE_SMOOTH)
            GL11.glLineWidth(prevWidth)
            GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, prevHint)
            GlStateManager.shadeModel(prevShade)
            if (prevLighting) GlStateManager.enableLighting() else GlStateManager.disableLighting()
            state.restore()
        }
        return calls
    }

    private fun drawDeferredPass(groupDepthTest: Boolean, shader: GlShader): Int {
        // Depth test is disabled (A1); the depth group only preserves the submission ordering.
        var calls = 0
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0)
        boxBatch.mesh(groupDepthTest)?.let { mesh ->
            if (Overlay3DShader.draw(mesh, mesh.mode)) calls++
        }
        calls += lineBatch.drawPassWith(groupDepthTest) { mesh, _ ->
            Overlay3DShader.draw(mesh, mesh.mode)
        }
        calls += drawDeferredMeshes(groupDepthTest, additive = false)
        calls += drawDeferredMeshes(groupDepthTest, additive = true)
        return calls
    }

    private fun drawDeferredMeshes(depthTest: Boolean, additive: Boolean): Int {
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
            if (Overlay3DShader.draw(slot.mesh, slot.mesh.mode)) calls++
        }
        return calls
    }

    private val intScratch = BufferUtils.createIntBuffer(16)

    private fun getInt(name: Int): Int {
        // LWJGL requires a 16-element scratch buffer for glGetInteger, even when reading a single value.
        intScratch.clear()
        GL11.glGetInteger(name, intScratch)
        return intScratch.get(0)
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
