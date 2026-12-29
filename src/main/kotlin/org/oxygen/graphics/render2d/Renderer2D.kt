package org.oxygen.graphics.render2d

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL15
import org.lwjgl.opengl.GL20
import org.oxygen.graphics.core.GlState
import org.oxygen.graphics.core.RectF
import org.oxygen.graphics.shaders.GlShader
import org.oxygen.graphics.shaders.UiShader
import org.oxygen.graphics.text.TextBridge
import org.oxygen.graphics.text.slug.SlugRenderer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * OxygenGraphics 2D renderer: turns [Render2DCommand] entries into one shared vertex batch and submits
 * them through the GLSL 120 `ui_oxygen` shader (SDF rounded rects / strokes / shadows / gradients /
 * rounded textures). Falls back to immediate-mode quads if the shader cannot be compiled.
 */
class Renderer2D {

    class Frame internal constructor(
        val virtualWidth: Float,
        val virtualHeight: Float,
        val canvasScale: Float,
        val originLogicalX: Float,
        val originLogicalY: Float,
        val framebufferWidth: Int,
        val framebufferHeight: Int,
        val pxPerUnit: Float,
        val originPxX: Float,
        val originPxY: Float
    )

    val stats = Render2DStats()

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private var shader: GlShader? = null
    private var shaderAttempted = false
    private var vboId = 0

    private val buffer = BufferUtils.createFloatBuffer(MAX_VERTICES * FLOATS_PER_VERTEX)
    private var batchVertices = 0
    private var batchTexture: Int? = null
    private var batchSegments: Render2DCommand.SegmentedShadow? = null
    private val segRectBuf = BufferUtils.createFloatBuffer(32 * 4)
    private val segColorBuf = BufferUtils.createFloatBuffer(32 * 4)

    private var currentFrame: Frame? = null

    fun begin(sr: ScaledResolution): Frame {
        val fw = max(1, mc.displayWidth)
        val fh = max(1, mc.displayHeight)
        val sw = sr.scaledWidth.toFloat().coerceAtLeast(1f)
        val sh = sr.scaledHeight.toFloat().coerceAtLeast(1f)
        val scale = max(0.0001f, min(sw / VIRTUAL_WIDTH, sh / VIRTUAL_HEIGHT))
        val originX = (sw - VIRTUAL_WIDTH * scale) * 0.5f
        val originY = (sh - VIRTUAL_HEIGHT * scale) * 0.5f
        val sf = sr.scaleFactor.toFloat().coerceAtLeast(1f)
        val pxPerUnit = scale * sf
        val frame = Frame(
            virtualWidth = VIRTUAL_WIDTH,
            virtualHeight = VIRTUAL_HEIGHT,
            canvasScale = scale,
            originLogicalX = originX,
            originLogicalY = originY,
            framebufferWidth = fw,
            framebufferHeight = fh,
            pxPerUnit = pxPerUnit,
            originPxX = originX * sf,
            originPxY = originY * sf
        )
        currentFrame = frame
        stats.reset()
        return frame
    }

    fun end(frame: Frame) {
        if (currentFrame === frame) currentFrame = null
    }

    fun dispose() {
        if (vboId != 0) {
            runCatching { GL15.glDeleteBuffers(vboId) }
            vboId = 0
        }
        // The ui_oxygen program is cached and shared through ShaderManager across every Renderer2D
        // (HUD elements, text, additional Compose hosts). Deleting it here invalidated the cached
        // GlShader held by surviving renderers, so the next world HUD draw called glUseProgram on a
        // deleted program (GL_INVALID_VALUE spam after closing a Compose screen). Only drop this
        // renderer's reference; ShaderManager owns the GL program lifetime.
        shader = null
        shaderAttempted = false
    }

    /** Submits the entries in order, batching compatible commands and restoring GL state afterwards. */
    fun draw(entries: List<LayerQueue2D.Entry>, frame: Frame) {
        if (entries.isEmpty()) return
        val sh = ensureShader()
        val saved = GlState.capture()
        // Consecutive Text commands share one GlState capture/restore and one SLUG vertex batch.
        // The SLUG text path saves and restores everything it touches (program, VBO, vertex attribs,
        // texture units, matrix), so per-command snapshots (~50 glGet* round trips per line) and
        // per-string drawBatch calls were pure overhead; one capture + one upload per contiguous run.
        var textState: GlState? = null
        fun closeTextRun() {
            val pending = textState ?: return
            textState = null
            SlugRenderer.endBatch()
            pending.restore()
            sh?.let { setupProjection(it, frame) }
        }
        try {
            setupPassState()
            batchVertices = 0
            batchTexture = null
            var scissorApplied = false
            var appliedScissor: RectF? = null

            for (entry in entries) {
                if (!scissorApplied || entry.scissor != appliedScissor) {
                    closeTextRun()
                    flushBatch(sh, frame)
                    applyScissor(entry.scissor, frame)
                    appliedScissor = entry.scissor
                    scissorApplied = true
                }
                val scissor = entry.scissor
                if (scissor != null && scissor.isEmpty) continue

                val cmd = entry.command
                if (cmd is Render2DCommand.Text) {
                    flushBatch(sh, frame)
                    if (textState == null) {
                        SlugRenderer.beginBatch()
                        textState = GlState.capture()
                    }
                    drawTextCommand(cmd, frame)
                } else {
                    closeTextRun()
                    if (sh == null) {
                        fallbackDraw(cmd, frame)
                    } else {
                        // Segmented shadow uniforms are shared by the batch, so isolate each command.
                        if (cmd is Render2DCommand.SegmentedShadow) {
                            if (batchSegments !== cmd) {
                                flushBatch(sh, frame)
                                batchSegments = cmd
                            }
                        } else if (batchSegments != null) {
                            flushBatch(sh, frame)
                            batchSegments = null
                        }
                        enqueue(cmd)
                    }
                }
            }
            closeTextRun()
            flushBatch(sh, frame)
        } finally {
            // A mid-run exception must not leave the renderer accumulating into a dead batch.
            if (SlugRenderer.isBatching()) SlugRenderer.cancelBatch()
            if (shader != null) {
                runCatching { disableAttribArrays() }
                runCatching { GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0) }
            }
            saved.restore()
        }
    }

    // ---------------------------------------------------------------- shader / state

    private fun ensureShader(): GlShader? {
        if (!shaderAttempted) {
            shaderAttempted = true
            shader = UiShader.get()
            if (shader == null) {
                System.err.println("[OxygenGraphics] ui_oxygen shader unavailable; using immediate-mode fallback")
            }
        }
        return shader
    }

    private fun setupPassState() {
        GlStateManager.disableDepth()
        GlStateManager.disableCull()
        GlStateManager.disableAlpha()
        GlStateManager.disableLighting()
        GlStateManager.disableTexture2D()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, 1, 0)
        GlStateManager.colorMask(true, true, true, true)
        GlStateManager.color(1f, 1f, 1f, 1f)
    }

    private fun setupProjection(sh: GlShader, frame: Frame) {
        sh.use()
        sh.uniform2f("uViewport", frame.framebufferWidth.toFloat(), frame.framebufferHeight.toFloat())
        sh.uniform2f("uOriginPx", frame.originPxX, frame.originPxY)
        sh.uniform1f("uPxPerUnit", frame.pxPerUnit)
        sh.uniform1f("uAA", 1f / max(0.0001f, frame.pxPerUnit))
    }

    private fun applyScissor(scissor: RectF?, frame: Frame) {
        if (scissor == null) {
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            return
        }
        val px0 = scissor.x * frame.pxPerUnit + frame.originPxX
        val py0 = scissor.y * frame.pxPerUnit + frame.originPxY
        val px1 = scissor.right * frame.pxPerUnit + frame.originPxX
        val py1 = scissor.bottom * frame.pxPerUnit + frame.originPxY
        val left = floor(px0).toInt().coerceIn(0, frame.framebufferWidth)
        val right = ceil(px1).toInt().coerceIn(0, frame.framebufferWidth)
        val top = floor(py0).toInt().coerceIn(0, frame.framebufferHeight)
        val bottom = ceil(py1).toInt().coerceIn(0, frame.framebufferHeight)
        val w = max(0, right - left)
        val h = max(0, bottom - top)
        GL11.glEnable(GL11.GL_SCISSOR_TEST)
        GL11.glScissor(left, frame.framebufferHeight - bottom, w, h)
    }

    // ---------------------------------------------------------------- batching

    private fun prepareBatch(texture: Int?) {
        if (batchVertices + VERTICES_PER_QUAD > MAX_VERTICES) {
            flushBatch(shader, currentFrame)
        }
        if (batchVertices > 0 && batchTexture != texture) {
            flushBatch(shader, currentFrame)
        }
        if (batchVertices == 0) batchTexture = texture
    }

    private fun flushBatch(sh: GlShader?, frame: Frame?) {
        if (batchVertices == 0) return
        if (sh == null || frame == null) {
            batchVertices = 0
            return
        }
        setupProjection(sh, frame)
        sh.uniform1i("uUseTexture", if (batchTexture != null) 1 else 0)
        sh.uniform1i("uTexture", 0)
        GlStateManager.bindTexture(batchTexture ?: 0)
        batchSegments?.let { uploadSegments(sh, it) }

        if (vboId == 0) {
            val ids = BufferUtils.createIntBuffer(1)
            GL15.glGenBuffers(ids)
            vboId = ids.get(0)
        }
        buffer.position(0)
        buffer.limit(batchVertices * FLOATS_PER_VERTEX)
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId)
        GL15.glBufferData(GL15.GL_ARRAY_BUFFER, buffer, GL15.GL_STREAM_DRAW)
        buffer.clear()

        val stride = FLOATS_PER_VERTEX * 4
        GL20.glEnableVertexAttribArray(0)
        GL20.glEnableVertexAttribArray(1)
        GL20.glEnableVertexAttribArray(2)
        GL20.glEnableVertexAttribArray(3)
        GL20.glEnableVertexAttribArray(4)
        GL20.glEnableVertexAttribArray(5)
        GL20.glEnableVertexAttribArray(6)
        GL20.glVertexAttribPointer(0, 2, GL11.GL_FLOAT, false, stride, 0L)
        GL20.glVertexAttribPointer(1, 2, GL11.GL_FLOAT, false, stride, 8L)
        GL20.glVertexAttribPointer(2, 2, GL11.GL_FLOAT, false, stride, 16L)
        GL20.glVertexAttribPointer(3, 4, GL11.GL_FLOAT, false, stride, 24L)
        GL20.glVertexAttribPointer(4, 2, GL11.GL_FLOAT, false, stride, 40L)
        GL20.glVertexAttribPointer(5, 4, GL11.GL_FLOAT, false, stride, 48L)
        GL20.glVertexAttribPointer(6, 4, GL11.GL_FLOAT, false, stride, 64L)

        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, batchVertices)

        disableAttribArrays()
        GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0)

        stats.recordDraw(batchVertices, batchVertices.toLong() * FLOATS_PER_VERTEX * 4L)
        batchVertices = 0
    }

    private fun disableAttribArrays() {
        for (i in 0..6) GL20.glDisableVertexAttribArray(i)
    }

    private fun uploadSegments(sh: GlShader, cmd: Render2DCommand.SegmentedShadow) {
        val rects = FloatArray(SEG_SLOTS * 4)
        val colors = FloatArray(SEG_SLOTS * 4)
        val count = cmd.count.coerceIn(0, SEG_SLOTS)
        val srcRects = cmd.segmentRects
        val srcColors = cmd.segmentColors
        val baseR = ((cmd.color shr 16) and 0xFF) / 255f
        val baseG = ((cmd.color shr 8) and 0xFF) / 255f
        val baseB = (cmd.color and 0xFF) / 255f
        val baseA = ((cmd.color ushr 24) and 0xFF) / 255f
        for (i in 0 until count) {
            val j = i * 4
            rects[j] = srcRects[j]
            rects[j + 1] = srcRects[j + 1]
            rects[j + 2] = max(0f, srcRects[j + 2])
            rects[j + 3] = max(0f, srcRects[j + 3])
            if (srcColors != null && j + 3 < srcColors.size) {
                colors[j] = srcColors[j]
                colors[j + 1] = srcColors[j + 1]
                colors[j + 2] = srcColors[j + 2]
                colors[j + 3] = srcColors[j + 3]
            } else {
                colors[j] = baseR
                colors[j + 1] = baseG
                colors[j + 2] = baseB
                colors[j + 3] = baseA
            }
        }
        sh.uniform1i("uSegCount", count)
        sh.uniform1f("uSegBlur", max(cmd.blur, 0.01f))
        segRectBuf.clear()
        segRectBuf.put(rects)
        segRectBuf.flip()
        segColorBuf.clear()
        segColorBuf.put(colors)
        segColorBuf.flip()
        sh.uniform4("uSegRects", segRectBuf)
        sh.uniform4("uSegColors", segColorBuf)
    }

    private fun enqueue(cmd: Render2DCommand) {
        when (cmd) {
            is Render2DCommand.RoundRect -> {
                val b = cmd.bounds
                val hw = b.w * 0.5f
                val hh = b.h * 0.5f
                val radius = cmd.radius.coerceIn(0f, min(hw, hh))
                val margin = 2.5f
                writeQuad(
                    b.centerX, b.centerY, hw, hh, hw + margin, hh + margin,
                    radius, 0f, 0f, MODE_FILL, 0f, 0f, 1f, 1f, cmd.color, cmd.color, null
                )
            }
            is Render2DCommand.Outline -> {
                val b = cmd.bounds
                val hw = b.w * 0.5f
                val hh = b.h * 0.5f
                val radius = cmd.radius.coerceIn(0f, min(hw, hh))
                val thickness = cmd.thickness.coerceIn(0f, min(hw, hh))
                val margin = 2.5f
                writeQuad(
                    b.centerX, b.centerY, hw, hh, hw + margin, hh + margin,
                    radius, thickness, 0f, MODE_STROKE, 0f, 0f, 1f, 1f, cmd.color, cmd.color, null
                )
            }
            is Render2DCommand.Shadow -> {
                val b = cmd.bounds
                val hw = b.w * 0.5f
                val hh = b.h * 0.5f
                val radius = cmd.radius.coerceIn(0f, min(hw, hh))
                val blur = max(cmd.blur, 0.01f)
                val margin = blur * 0.5f + 2.5f
                writeQuad(
                    b.centerX, b.centerY + cmd.offsetY, hw, hh, hw + margin, hh + margin,
                    radius, blur, 0f, MODE_SHADOW, 0f, 0f, 1f, 1f, cmd.color, cmd.color, null
                )
            }
            is Render2DCommand.Gradient -> {
                val b = cmd.bounds
                val hw = b.w * 0.5f
                val hh = b.h * 0.5f
                val radius = cmd.radius.coerceIn(0f, min(hw, hh))
                val margin = 2.5f
                val mode = if (cmd.vertical) MODE_VERTICAL_GRADIENT else MODE_HORIZONTAL_GRADIENT
                writeQuad(
                    b.centerX, b.centerY, hw, hh, hw + margin, hh + margin,
                    radius, 0f, 0f, mode, 0f, 0f, 1f, 1f, cmd.startColor, cmd.endColor, null
                )
            }
            is Render2DCommand.Texture -> {
                val b = cmd.bounds
                val hw = b.w * 0.5f
                val hh = b.h * 0.5f
                val radius = cmd.radius.coerceIn(0f, min(hw, hh))
                val margin = 2.5f
                writeQuad(
                    b.centerX, b.centerY, hw, hh, hw + margin, hh + margin,
                    radius, 0f, 0f, MODE_FILL, cmd.u0, cmd.v0, cmd.u1, cmd.v1,
                    cmd.color, cmd.color, cmd.textureId
                )
            }
            is Render2DCommand.SegmentedShadow -> {
                val b = cmd.bounds
                writeQuad(
                    b.centerX, b.centerY, b.w * 0.5f, b.h * 0.5f, b.w * 0.5f, b.h * 0.5f,
                    0f, cmd.blur, 0f, MODE_SEGMENTED_SHADOW,
                    0f, 0f, 1f, 1f, cmd.color, cmd.color, null, worldLocal = true
                )
            }
            is Render2DCommand.Text -> {
                // Handled directly in draw(); keep exhaustive when.
            }
        }
    }

    private fun writeQuad(
        centerX: Float, centerY: Float,
        halfW: Float, halfH: Float,
        quadHalfW: Float, quadHalfH: Float,
        radius: Float, paramA: Float, paramB: Float, mode: Float,
        u0: Float, v0: Float, u1: Float, v1: Float,
        color: Int, color2: Int, texture: Int?,
        worldLocal: Boolean = false
    ) {
        prepareBatch(texture)
        val lx = floatArrayOf(-quadHalfW, quadHalfW, quadHalfW, -quadHalfW)
        val ly = floatArrayOf(-quadHalfH, -quadHalfH, quadHalfH, quadHalfH)
        val uu = floatArrayOf(u0, u1, u1, u0)
        val vv = floatArrayOf(v0, v0, v1, v1)
        for (i in TRIANGLE_INDICES) {
            buffer.put(centerX + lx[i])
            buffer.put(centerY + ly[i])
            buffer.put(if (worldLocal) centerX + lx[i] else lx[i])
            buffer.put(if (worldLocal) centerY + ly[i] else ly[i])
            buffer.put(halfW)
            buffer.put(halfH)
            buffer.put(radius)
            buffer.put(paramA)
            buffer.put(paramB)
            buffer.put(mode)
            buffer.put(uu[i])
            buffer.put(vv[i])
            putColor(color)
            putColor(color2)
            batchVertices++
        }
    }

    private fun putColor(color: Int) {
        buffer.put(((color shr 16) and 0xFF) / 255f)
        buffer.put(((color shr 8) and 0xFF) / 255f)
        buffer.put((color and 0xFF) / 255f)
        buffer.put(((color ushr 24) and 0xFF) / 255f)
    }

    // ---------------------------------------------------------------- text

    private fun drawTextCommand(cmd: Render2DCommand.Text, frame: Frame) {
        // TextBridge mirrors FlatUi's text math, which expects the caller's modelview to already
        // contain the virtual canvas transform (translate origin, scale canvasScale). Our vertex
        // shader bypasses the fixed matrix, so install it here around the font draw. GL state
        // save/restore is owned by draw() once per contiguous Text run.
        GlStateManager.pushMatrix()
        GlStateManager.translate(frame.originLogicalX, frame.originLogicalY, 0f)
        GlStateManager.scale(frame.canvasScale, frame.canvasScale, 1f)
        try {
            TextBridge.drawText(
                text = cmd.text,
                vx = cmd.x,
                vy = cmd.y,
                baseSize = cmd.baseSize,
                color = cmd.color,
                centered = cmd.centered,
                tracking = cmd.tracking,
                canvasScale = frame.canvasScale,
                originX = frame.originLogicalX,
                originY = frame.originLogicalY,
                fontName = cmd.fontName,
                shadow = cmd.shadow,
                glowRadius = cmd.glowRadius,
                glowPasses = cmd.glowPasses
            )
        } finally {
            GlStateManager.popMatrix()
        }
        stats.recordText()
    }

    // ---------------------------------------------------------------- fallback (no shader)

    private fun fallbackDraw(cmd: Render2DCommand, frame: Frame) {
        if (!WARN_FALLBACK) {
            WARN_FALLBACK = true
            System.err.println("[OxygenGraphics] Renderer2D running in immediate-mode fallback")
        }
        when (cmd) {
            is Render2DCommand.RoundRect -> fallbackQuad(cmd.bounds, cmd.color, frame)
            is Render2DCommand.Outline -> fallbackOutline(cmd, frame)
            is Render2DCommand.Gradient -> fallbackQuad(cmd.bounds, cmd.startColor, frame)
            is Render2DCommand.Texture -> fallbackTexture(cmd, frame)
            is Render2DCommand.Shadow, is Render2DCommand.SegmentedShadow, is Render2DCommand.Text -> {
            }
        }
    }

    private fun withFallbackMatrix(frame: Frame, block: () -> Unit) {
        GlStateManager.matrixMode(GL11.GL_PROJECTION)
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        GlStateManager.ortho(0.0, frame.framebufferWidth.toDouble(), frame.framebufferHeight.toDouble(), 0.0, -1.0, 1.0)
        GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        GlStateManager.pushMatrix()
        GlStateManager.loadIdentity()
        try {
            block()
        } finally {
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_PROJECTION)
            GlStateManager.popMatrix()
            GlStateManager.matrixMode(GL11.GL_MODELVIEW)
        }
    }

    private fun fallbackQuad(bounds: RectF, color: Int, frame: Frame) {
        withFallbackMatrix(frame) {
            GlStateManager.color(
                ((color shr 16) and 0xFF) / 255f,
                ((color shr 8) and 0xFF) / 255f,
                (color and 0xFF) / 255f,
                ((color ushr 24) and 0xFF) / 255f
            )
            val x0 = bounds.x * frame.pxPerUnit + frame.originPxX
            val y0 = bounds.y * frame.pxPerUnit + frame.originPxY
            val x1 = bounds.right * frame.pxPerUnit + frame.originPxX
            val y1 = bounds.bottom * frame.pxPerUnit + frame.originPxY
            GL11.glBegin(GL11.GL_QUADS)
            GL11.glVertex2f(x0, y0)
            GL11.glVertex2f(x1, y0)
            GL11.glVertex2f(x1, y1)
            GL11.glVertex2f(x0, y1)
            GL11.glEnd()
            GlStateManager.color(1f, 1f, 1f, 1f)
        }
    }

    private fun fallbackOutline(cmd: Render2DCommand.Outline, frame: Frame) {
        val b = cmd.bounds
        withFallbackMatrix(frame) {
            GlStateManager.color(
                ((cmd.color shr 16) and 0xFF) / 255f,
                ((cmd.color shr 8) and 0xFF) / 255f,
                (cmd.color and 0xFF) / 255f,
                ((cmd.color ushr 24) and 0xFF) / 255f
            )
            val x0 = b.x * frame.pxPerUnit + frame.originPxX
            val y0 = b.y * frame.pxPerUnit + frame.originPxY
            val x1 = b.right * frame.pxPerUnit + frame.originPxX
            val y1 = b.bottom * frame.pxPerUnit + frame.originPxY
            val t = min(max(1f, cmd.thickness * frame.pxPerUnit), min(x1 - x0, y1 - y0) * 0.5f)
            if (t > 0f) {
                // Four edge bars instead of a solid fill so content under the outline stays readable.
                GL11.glBegin(GL11.GL_QUADS)
                // top
                GL11.glVertex2f(x0, y0); GL11.glVertex2f(x1, y0)
                GL11.glVertex2f(x1, y0 + t); GL11.glVertex2f(x0, y0 + t)
                // bottom
                GL11.glVertex2f(x0, y1 - t); GL11.glVertex2f(x1, y1 - t)
                GL11.glVertex2f(x1, y1); GL11.glVertex2f(x0, y1)
                // left
                GL11.glVertex2f(x0, y0 + t); GL11.glVertex2f(x0 + t, y0 + t)
                GL11.glVertex2f(x0 + t, y1 - t); GL11.glVertex2f(x0, y1 - t)
                // right
                GL11.glVertex2f(x1 - t, y0 + t); GL11.glVertex2f(x1, y0 + t)
                GL11.glVertex2f(x1, y1 - t); GL11.glVertex2f(x1 - t, y1 - t)
                GL11.glEnd()
            }
            GlStateManager.color(1f, 1f, 1f, 1f)
        }
    }

    private fun fallbackTexture(cmd: Render2DCommand.Texture, frame: Frame) {
        withFallbackMatrix(frame) {
            GlStateManager.enableTexture2D()
            GlStateManager.bindTexture(cmd.textureId)
            GlStateManager.color(
                ((cmd.color shr 16) and 0xFF) / 255f,
                ((cmd.color shr 8) and 0xFF) / 255f,
                (cmd.color and 0xFF) / 255f,
                ((cmd.color ushr 24) and 0xFF) / 255f
            )
            val x0 = cmd.bounds.x * frame.pxPerUnit + frame.originPxX
            val y0 = cmd.bounds.y * frame.pxPerUnit + frame.originPxY
            val x1 = cmd.bounds.right * frame.pxPerUnit + frame.originPxX
            val y1 = cmd.bounds.bottom * frame.pxPerUnit + frame.originPxY
            GL11.glBegin(GL11.GL_QUADS)
            GL11.glTexCoord2f(cmd.u0, cmd.v0); GL11.glVertex2f(x0, y0)
            GL11.glTexCoord2f(cmd.u1, cmd.v0); GL11.glVertex2f(x1, y0)
            GL11.glTexCoord2f(cmd.u1, cmd.v1); GL11.glVertex2f(x1, y1)
            GL11.glTexCoord2f(cmd.u0, cmd.v1); GL11.glVertex2f(x0, y1)
            GL11.glEnd()
            GlStateManager.color(1f, 1f, 1f, 1f)
            GlStateManager.bindTexture(0)
            GlStateManager.disableTexture2D()
        }
    }

    companion object {
        const val VIRTUAL_WIDTH = 1920f
        const val VIRTUAL_HEIGHT = 1080f

        private const val FLOATS_PER_VERTEX = 20
        private const val VERTICES_PER_QUAD = 6
        private const val MAX_VERTICES = 4096
        private const val MODE_FILL = 0f
        private const val MODE_STROKE = 1f
        private const val MODE_SHADOW = 2f
        private const val MODE_HORIZONTAL_GRADIENT = 3f
        private const val MODE_VERTICAL_GRADIENT = 4f
        private const val MODE_SEGMENTED_SHADOW = 5f
        private const val SEG_SLOTS = 32
        private val TRIANGLE_INDICES = intArrayOf(0, 1, 2, 0, 2, 3)
        private var WARN_FALLBACK = false
    }
}
