package org.oxygen.gui.splash

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.Display
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.lwjgl.opengl.GL30
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.IntBuffer
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object SplashAnimation {

    private const val DESIGN_W = 1920F
    private const val DESIGN_H = 1080F
    private const val CX = 960F
    private const val CY = 486F
    private const val WORD_CY = CY + 6F
    private const val BIG = 372F
    private const val TRACE_O = 304F
    private const val FINAL_O = 256F
    private const val FONT_SIZE = 196F
    private const val WORD = "Oxygen"
    private const val BAR_W = 760F
    private const val BAR_Y = 958F
    private const val BAR_H = 8F
    private const val TERMS = 110
    private const val SAMPLES = 512
    private const val PATH = 720
    private const val OS = 256F
    private const val GLYPH_CANVAS = 320
    private const val PAPER = GLYPH_CANVAS / OS

    private const val INK_R = 240
    private const val INK_G = 245
    private const val INK_B = 255

    private var glyphTex = 0
    private var grainTex = 0
    private val LETTER_TEX = IntArray(WORD.length)
    private val ADVANCE = FloatArray(WORD.length)
    private var wordWidth = 0F
    private var offX = 0F
    private var offY = 0F
    private var freq = IntArray(0)
    private var re = FloatArray(0)
    private var im = FloatArray(0)
    private var pathX = FloatArray(0)
    private var pathY = FloatArray(0)
    private var font15: SplashGlyphFont? = null
    private var font12: SplashGlyphFont? = null

    private var started = 0L
    private var lastFrame = 0L
    private var pxScale = 1F
    private var initialized = false
    private var failed = false
    private var finished = false
    private var completing = false
    @Volatile
    private var mainThread: Thread? = null
    private var lastPump = 0L
    private val STAGE = SplashStage()
    private val VIEWPORT: IntBuffer = BufferUtils.createIntBuffer(16)

    private val lwjglShim: Boolean = try {
        Class.forName("org.lwjgl.glfw.GLFW")
        true
    } catch (_: Throwable) {
        false
    }

    @JvmStatic
    fun useSplashThread(): Boolean = !lwjglShim

    @JvmStatic
    fun prepare() {
        mainThread = Thread.currentThread()
        if (initialized || failed || !Display.isCreated()) return
        try {
            initialize()
        } catch (t: Throwable) {
            fail(t)
        }
    }

    @JvmStatic
    fun available(): Boolean = !failed

    @JvmStatic
    fun loadingStage(state: String) {
        SplashStage.advance(state)
    }

    @JvmStatic
    fun draw() {
        drawFrame()
    }

    @JvmStatic
    fun pump() {
        if (useSplashThread()) return
        val main = mainThread ?: return
        if (Thread.currentThread() !== main) return
        if (finished || failed || !initialized || !Display.isCreated()) return
        val now = System.nanoTime()
        if (now - lastPump < 16_666_667L) return
        lastPump = now
        var prevFbo = 0
        var fboSwitched = false
        try {
            prevFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, 0)
            fboSwitched = true
        } catch (_: Throwable) {
        }
        try {
            drawFrame()
            Display.update()
        } catch (_: Throwable) {
        } finally {
            if (fboSwitched) {
                try {
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prevFbo)
                } catch (_: Throwable) {
                }
            }
        }
    }

    @JvmStatic
    fun finish() {
        if (finished) return
        val canPresent = !failed && initialized && started != 0L && Display.isCreated()
        if (canPresent) {
            completing = true
            try {
                drawFrame()
                Display.update()
            } catch (ignored: Throwable) {
            } finally {
                completing = false
            }
        }
        finished = true
        deleteAllTextures()
    }

    private fun fail(t: Throwable) {
        failed = true
        println("[Oxygen] Splash animation disabled: $t")
        t.printStackTrace()
    }

    private fun initialize() {
        var base = Font("SansSerif", Font.PLAIN, FONT_SIZE.toInt())
        SplashAnimation::class.java.getResourceAsStream("/assets/oxygen/fonts/MiSans-Medium.ttf")?.use { input ->
            base = Font.createFont(Font.TRUETYPE_FONT, input)
        }
        val big = base.deriveFont(FONT_SIZE)

        val baseline = findBaseline(big, 'O', 300F, GLYPH_CANVAS / 2F)

        val oImg = renderGlyph(big, 'O', baseline)
        glyphTex = uploadTexture(oImg, false)
        try {
            buildSeries(oImg)
        } catch (t: Throwable) {
            freq = IntArray(0)
        }

        wordWidth = 0F
        for (i in WORD.indices) {
            val ch = WORD[i]
            val adv = measureAdvance(big, ch) + if (i < WORD.length - 1) 5F else 0F
            ADVANCE[i] = adv
            wordWidth += adv
            if (i == 0) continue
            LETTER_TEX[i] = uploadTexture(renderGlyph(big, ch, baseline), false)
        }

        font15 = SplashGlyphFont(base, 15F)
        font12 = SplashGlyphFont(base, 12F)
        grainTex = uploadTexture(buildGrain(), true)
        initialized = true
        println("[Oxygen] Animated splash initialized (${freq.size} epicycles)")
    }

    private fun findBaseline(font: Font, ch: Char, guess: Float, targetCenter: Float): Float {
        val size = 512
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        quality(g)
        g.color = Color.WHITE
        g.font = font
        g.drawString(ch.toString(), size / 2F - measureAdvance(font, ch) / 2F, guess)
        g.dispose()
        var minY = size
        var maxY = -1
        for (y in 0 until size) {
            for (x in 0 until size) {
                if ((img.getRGB(x, y) ushr 24) and 0xFF > 100) {
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxY < 0) return guess
        val c = (minY + maxY + 1) / 2F
        return guess + (targetCenter - c)
    }

    private fun renderGlyph(font: Font, ch: Char, baseline: Float): BufferedImage {
        val img = BufferedImage(GLYPH_CANVAS, GLYPH_CANVAS, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        quality(g)
        g.color = Color.WHITE
        g.font = font
        g.drawString(ch.toString(), GLYPH_CANVAS / 2F - measureAdvance(font, ch) / 2F, baseline)
        g.dispose()
        return img
    }

    private fun measureAdvance(font: Font, ch: Char): Float {
        val tmp = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        val g = tmp.createGraphics()
        g.font = font
        val adv = font.createGlyphVector(g.fontRenderContext, charArrayOf(ch)).getGlyphMetrics(0).advanceX
        g.dispose()
        return adv
    }

    private fun buildGrain(): BufferedImage {
        val n = 128
        val img = BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until n) {
            for (x in 0 until n) {
                val i = y * n + x
                val v = 180 + floor(rnd(i, 9) * 75).toInt()
                val a = 6 + floor(rnd(i, 3) * 8).toInt()
                img.setRGB(x, y, (a shl 24) or (v shl 16) or (v shl 8) or v)
            }
        }
        return img
    }

    private fun buildSeries(image: BufferedImage) {
        val w = image.width
        val h = image.height
        val mask = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                mask[y * w + x] = (image.getRGB(x, y) ushr 24) and 0xFF > 100
            }
        }

        val label = IntArray(w * h)
        val stack = IntArray(w * h)
        var next = 1
        var best = 0
        var bestSize = 0
        for (i in mask.indices) {
            if (!mask[i] || label[i] != 0) continue
            var top = 0
            var count = 0
            stack[top++] = i
            label[i] = next
            while (top > 0) {
                val p = stack[--top]
                count++
                val px = p % w
                val py = p / w
                val around = intArrayOf(
                    if (px > 0) p - 1 else -1,
                    if (px < w - 1) p + 1 else -1,
                    if (py > 0) p - w else -1,
                    if (py < h - 1) p + w else -1
                )
                for (q in around) {
                    if (q >= 0 && mask[q] && label[q] == 0) {
                        label[q] = next
                        stack[top++] = q
                    }
                }
            }
            if (count > bestSize) {
                bestSize = count
                best = next
            }
            next++
        }
        var start = -1
        for (i in mask.indices) {
            mask[i] = label[i] == best && best != 0
            if (mask[i] && start < 0) start = i
        }
        if (start < 0) return

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        for (i in mask.indices) {
            if (!mask[i]) continue
            val mx = i % w
            val my = i / w
            if (mx < minX) minX = mx
            if (mx > maxX) maxX = mx
            if (my < minY) minY = my
            if (my > maxY) maxY = my
        }
        offX = (minX + maxX + 1) / 2F - w / 2F
        offY = (minY + maxY + 1) / 2F - h / 2F

        val dx = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        val dy = intArrayOf(0, -1, -1, -1, 0, 1, 1, 1)
        val sx = start % w
        val sy = start / w
        var x = sx
        var y = sy
        var dir = 0
        val outline = ArrayList<FloatArray>()
        var step = 0
        while (step < w * h * 4) {
            outline.add(floatArrayOf(x + 0.5F - w / 2F - offX, y + 0.5F - h / 2F - offY))
            var moved = false
            for (k in 0 until 8) {
                val d = (dir + k) % 8
                val nx = x + dx[d]
                val ny = y + dy[d]
                if (nx in 0 until w && ny in 0 until h && mask[ny * w + nx]) {
                    x = nx
                    y = ny
                    dir = (d + 5) % 8
                    moved = true
                    break
                }
            }
            step++
            if (!moved || (x == sx && y == sy && outline.size > 2)) break
        }
        if (outline.size < 16) return

        val n = outline.size
        val length = FloatArray(n + 1)
        for (i in 0 until n) {
            val a = outline[i]
            val b = outline[(i + 1) % n]
            length[i + 1] = length[i] + hypot((b[0] - a[0]).toDouble(), (b[1] - a[1]).toDouble()).toFloat()
        }
        val total = length[n]
        val zr = FloatArray(SAMPLES)
        val zi = FloatArray(SAMPLES)
        var seg = 0
        for (s in 0 until SAMPLES) {
            val target = total * s / SAMPLES
            while (seg < n - 1 && length[seg + 1] < target) seg++
            val span = max(1e-4F, length[seg + 1] - length[seg])
            val u = (target - length[seg]) / span
            val a = outline[seg]
            val b = outline[seg + 1]
            zr[s] = mix(a[0], b[0], u)
            zi[s] = mix(a[1], b[1], u)
        }

        val cr = FloatArray(SAMPLES)
        val ci = FloatArray(SAMPLES)
        for (k in 0 until SAMPLES) {
            var sr = 0.0
            var si = 0.0
            for (s in 0 until SAMPLES) {
                val a = -2 * Math.PI * k * s / SAMPLES
                val c = cos(a)
                val sn = sin(a)
                sr += zr[s] * c - zi[s] * sn
                si += zr[s] * sn + zi[s] * c
            }
            cr[k] = (sr / SAMPLES).toFloat()
            ci[k] = (si / SAMPLES).toFloat()
        }
        val order = (0 until SAMPLES).sortedByDescending { k -> cr[k] * cr[k] + ci[k] * ci[k] }
        val terms = min(TERMS, SAMPLES)
        val f = IntArray(terms)
        val r = FloatArray(terms)
        val i2 = FloatArray(terms)
        for (k in 0 until terms) {
            val idx = order[k]
            f[k] = if (idx <= SAMPLES / 2) idx else idx - SAMPLES
            r[k] = cr[idx]
            i2[k] = ci[idx]
        }
        val px = FloatArray(PATH + 1)
        val py = FloatArray(PATH + 1)
        for (p in 0..PATH) {
            val theta = 2 * Math.PI * p / PATH
            var sxv = 0.0
            var syv = 0.0
            for (k in 0 until terms) {
                val a = f[k] * theta
                val c = cos(a)
                val sn = sin(a)
                sxv += r[k] * c - i2[k] * sn
                syv += r[k] * sn + i2[k] * c
            }
            px[p] = sxv.toFloat()
            py[p] = syv.toFloat()
        }
        freq = f
        re = r
        im = i2
        pathX = px
        pathY = py
    }

    private fun drawFrame() {
        if (finished || failed || !Display.isCreated()) return
        val pw = max(1, Display.getWidth())
        val ph = max(1, Display.getHeight())
        val scale = min(pw / DESIGN_W, ph / DESIGN_H)
        if (scale <= 0F) return
        if (!initialized) {
            try {
                initialize()
            } catch (t: Throwable) {
                fail(t)
                return
            }
        }
        pxScale = scale
        val w = pw / scale
        val h = ph / scale
        val stageX = w / 2F - DESIGN_W / 2F
        val stageY = h / 2F - DESIGN_H / 2F

        if (started == 0L) {
            started = System.nanoTime()
            lastFrame = started
        }
        val now = System.nanoTime()
        var dt = (now - lastFrame) / 1.0e9F
        lastFrame = now
        if (dt <= 0F || dt > 0.25F) dt = 1F / 60F
        val t = (now - started) / 1.0e9F

        VIEWPORT.clear()
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT)
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS)
        GL11.glMatrixMode(GL11.GL_PROJECTION)
        GL11.glPushMatrix()
        GL11.glLoadIdentity()
        GL11.glOrtho(0.0, w.toDouble(), h.toDouble(), 0.0, -1.0, 1.0)
        GL11.glMatrixMode(GL11.GL_MODELVIEW)
        GL11.glPushMatrix()
        GL11.glLoadIdentity()
        try {
            GL11.glViewport(0, 0, pw, ph)
            GL11.glDisable(GL11.GL_DEPTH_TEST)
            GL11.glDisable(GL11.GL_LIGHTING)
            GL11.glDisable(GL11.GL_ALPHA_TEST)
            GL11.glDisable(GL11.GL_CULL_FACE)
            GL11.glDisable(GL11.GL_SCISSOR_TEST)
            GL11.glDisable(GL11.GL_FOG)
            GL11.glEnable(GL11.GL_BLEND)
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA)
            GL11.glEnable(GL11.GL_LINE_SMOOTH)
            GL11.glHint(GL11.GL_LINE_SMOOTH_HINT, GL11.GL_NICEST)
            GL11.glShadeModel(GL11.GL_SMOOTH)
            GL11.glDisable(GL11.GL_TEXTURE_2D)

            GL11.glClearColor(4 / 255F, 6 / 255F, 11 / 255F, 1F)
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT)

            GL11.glTranslatef(stageX, stageY, 0F)
            render(t, dt)
        } catch (t2: Throwable) {
            fail(t2)
        } finally {
            GL11.glMatrixMode(GL11.GL_MODELVIEW)
            GL11.glPopMatrix()
            GL11.glMatrixMode(GL11.GL_PROJECTION)
            GL11.glPopMatrix()
            GL11.glPopAttrib()
            GL11.glViewport(VIEWPORT.get(0), VIEWPORT.get(1), VIEWPORT.get(2), VIEWPORT.get(3))
        }
    }

    private fun render(t: Float, dt: Float) {
        radialGradient(
            CX, CY - 40F, 1050F,
            intArrayOf(rgbaF(72, 102, 235, 0.115F), rgbaF(40, 60, 140, 0.045F), 0x00000000),
            floatArrayOf(0F, 0.45F, 1F)
        )
        drawGrain()

        val intro = emphasized(t / 0.7F)
        val trace = smooth((t - 0.35F) / 3.0F)
        val reveal = standard((t - 3.35F) / 0.6F)
        val settle = emphasized((t - 3.7F) / 1.0F)
        val traced = freq.isNotEmpty()
        val revealEased = if (traced) reveal else intro
        val idle = smooth((t - 5.0F) / 0.8F)
        val dust = smooth((t - 9.4F) / 0.9F)

        val wordLeft = CX - wordWidth / 2F
        val oCellCx = wordLeft + ADVANCE[0] / 2F

        val containerScale = mix(mix(0.6F, 1F, intro), 0.88F, settle)
        val containerAlpha = intro * (1F - settle)
        val containerSize = BIG * containerScale

        val oSideTrace = TRACE_O * mix(mix(0.6F, 1F, intro), 1F, settle)
        val oSide = mix(oSideTrace, FINAL_O, settle)
        val oCx = mix(CX, oCellCx + 1F, settle)
        val oCy = mix(CY, WORD_CY, settle)

        val lightBase = (0.55F + 0.10F * sin(t * 1.6).toFloat() * idle + (1F - settle) * 0.35F) * intro
        val lightFlash = 0.55F * pulse(t, 3.35F, 0.9F)
        val glowCy = mix(CY, WORD_CY, settle)
        val glowR = mix(BIG * 1.55F, wordWidth * 0.74F, settle)
        val glowA = mix(1F, 0.82F, settle)
        if (lightBase + lightFlash > 0.01F) {
            val k = lightBase + lightFlash
            radialGradient(
                CX, glowCy, glowR, intArrayOf(
                    rgbaF(123, 152, 255, 0.16F * k * glowA),
                    rgbaF(210, 222, 255, 0.17F * k * glowA),
                    0x00000000
                ), floatArrayOf(0F, 0.42F, 1F)
            )
        }

        openingSeeds(CX, CY, t)
        tonalLayers(CX, CY, containerSize, containerAlpha, t, settle)
        contourMotion(CX, CY, containerSize, t, intro, revealEased)
        ripples(CX, CY, t)
        if (settle > 0.01F) {
            periodicRipple(CX, mix(CY, WORD_CY, settle), max(BIG * 0.62F, wordWidth * 0.55F), t, settle)
        }
        if (containerAlpha > 0.004F) {
            fillRR(
                CX - containerSize / 2F, CY - containerSize / 2F, containerSize, containerSize,
                containerSize / 2F, 0xFFFFFFFF.toInt(), 0.045F * containerAlpha
            )
            strokeRR(
                CX - containerSize / 2F, CY - containerSize / 2F, containerSize, containerSize,
                containerSize / 2F, 0xFFFFFFFF.toInt(), 0.16F * containerAlpha, 2F
            )
        }
        val unit = oSideTrace / OS
        val epiAlpha = intro * (1F - revealEased)
        if (traced && epiAlpha > 0.01F) epicycles(CX, CY, unit, trace, epiAlpha)
        if (traced) burst(CX, CY, (BIG * 0.72F) / OS, t)
        val glyphK = oSide / OS
        val glyphZoom = mix(0.92F, 1F, revealEased)
        val gs = oSide * glyphZoom
        if (revealEased > 0.01F) {
            val cs = gs * PAPER
            drawTextureTinted(
                glyphTex,
                oCx - cs / 2F - offX * glyphK, oCy - cs / 2F - offY * glyphK,
                cs, cs, revealEased, 1F, 1F, 1F
            )
        }
        brackets(wordLeft, wordWidth, t, idle)
        waitingDust(wordLeft, wordWidth, t, dust)
        drawWordmark(t)
        drawProgress(t, dt)
    }

    private fun drawGrain() {
        if (grainTex == 0) return
        GL11.glEnable(GL11.GL_TEXTURE_2D)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, grainTex)
        GL11.glColor4f(1F, 1F, 1F, 0.55F)
        val u = DESIGN_W / 128F
        val v = DESIGN_H / 128F
        GL11.glBegin(GL11.GL_QUADS)
        GL11.glTexCoord2f(0F, 0F); GL11.glVertex2f(0F, 0F)
        GL11.glTexCoord2f(0F, v); GL11.glVertex2f(0F, DESIGN_H)
        GL11.glTexCoord2f(u, v); GL11.glVertex2f(DESIGN_W, DESIGN_H)
        GL11.glTexCoord2f(u, 0F); GL11.glVertex2f(DESIGN_W, 0F)
        GL11.glEnd()
        GL11.glDisable(GL11.GL_TEXTURE_2D)
    }

    private fun openingSeeds(x: Float, y: Float, t: Float) {
        if (t >= 1.15F) return
        for (i in 0 until 4) {
            val age = t - i * 0.055F
            val p = emphasized(age / 0.8F)
            val a = smooth(age / 0.18F) * (1F - smooth((age - 0.5F) / 0.4F))
            if (a <= 0.003F) continue
            val angle = i * Math.PI / 2 - Math.PI / 4 + (1 - p) * 0.35
            val distance = mix(330F, 48F, p)
            val px = x + cos(angle).toFloat() * distance
            val py = y + sin(angle).toFloat() * distance
            val w = mix(56F, 21F, p)
            val h = mix(21F, 11F, p)
            GL11.glPushMatrix()
            GL11.glTranslatef(px, py, 0F)
            GL11.glRotatef(Math.toDegrees(angle).toFloat(), 0F, 0F, 1F)
            fillRRHorizontalGradient(
                -w / 2F, -h / 2F, w, h, h / 2F, -w / 2F, w / 2F,
                intArrayOf(rgbaF(160, 184, 255, 0.62F * a), rgbaF(107, 138, 246, 0.42F * a)),
                floatArrayOf(0F, 1F), 1F
            )
            GL11.glPopMatrix()
        }
    }

    private fun tonalLayers(x: Float, y: Float, size: Float, alphaIn: Float, t: Float, settle: Float) {
        if (size <= 0F) return
        val a = emphasized((t - 3.3F) / 0.85F) * alphaIn
        if (a <= 0.003F) return
        val radius = size / 2F
        for (i in 1 downTo 0) {
            val side = if (i == 0) -1F else 1F
            val sway = sin(t * 0.7F + i * 1.8F).toFloat()
            val angle = side * (8F + 5F * (1F - settle) + 1.5F * sway) * Math.PI.toFloat() / 180F * a
            val extent = size * (1.06F + 0.04F * i)
            GL11.glPushMatrix()
            GL11.glTranslatef(x + side * 10F * a, y + 6F * a, 0F)
            GL11.glRotatef(Math.toDegrees(angle.toDouble()).toFloat(), 0F, 0F, 1F)
            fillRR(
                -extent / 2F, -extent / 2F, extent, extent, radius * 1.06F,
                0xFFFFFFFF.toInt(), (if (i == 0) 0.042F else 0.032F) * a
            )
            strokeRR(
                -extent / 2F, -extent / 2F, extent, extent, radius * 1.06F,
                0xFFFFFFFF.toInt(), 0.10F * a, 1.6F
            )
            GL11.glPopMatrix()
        }
    }

    private fun contourMotion(x: Float, y: Float, size: Float, t: Float, intro: Float, reveal: Float) {
        val a = intro * (1F - reveal) * 0.55F
        if (a <= 0.003F) return
        val r = size / 2F + 32F
        arcStroke(x, y, r, t * 28F - 110F, 74F * intro, 3F, 0xFFFFFFFF.toInt(), a * 0.55F)
        arcStroke(x, y, r + 18F, 146F - t * 20F, 44F * intro, 2F, rgbF(123, 152, 255), a * 0.75F)
    }

    private fun ripples(x: Float, y: Float, t: Float) {
        for (i in 0 until 3) {
            val k = (t - 3.35F - i * 0.16F) / 1.05F
            if (k > 0F && k < 1F) {
                val r = BIG / 2F + emphasized(k) * 280F
                circleStroke(x, y, r, 2.6F, rgbF(180, 200, 255), (1F - k) * (1F - k) * 0.32F)
            }
        }
    }

    private fun periodicRipple(x: Float, y: Float, radius: Float, t: Float, settle: Float) {
        if (t <= 5.6F) return
        val k = ((t - 5.6F) % 3.8F) / 1.6F
        if (k >= 1F) return
        val rx = radius + emphasized(k) * 120F
        val ry = min(rx, 170F + emphasized(k) * 60F)
        ellipseStroke(x, y, rx, ry, 2F, 0xFFFFFFFF.toInt(), (1F - k) * (1F - k) * 0.095F * (0.5F + 0.5F * settle))
    }

    private fun epicycles(cx: Float, cy: Float, unit: Float, progress: Float, alpha: Float) {
        val theta = 2 * Math.PI * progress
        var x = cx
        var y = cy
        for (k in freq.indices) {
            val a = freq[k] * theta
            val c = cos(a)
            val s = sin(a)
            val nx = x + unit * (re[k] * c - im[k] * s).toFloat()
            val ny = y + unit * (re[k] * s + im[k] * c).toFloat()
            val radius = unit * hypot(re[k].toDouble(), im[k].toDouble()).toFloat()
            if (freq[k] != 0 && radius > 1.1F) {
                val weight = min(1F, radius / 34F)
                circleStroke(x, y, radius, 1.4F, rgbF(150, 175, 255), alpha * (0.07F + 0.16F * weight))
                line(x, y, nx, ny, 1.4F, rgbF(190, 208, 255), alpha * (0.16F + 0.30F * weight))
            }
            x = nx
            y = ny
        }
        val end = min(PATH, floor(progress * PATH).toInt())
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        GL11.glColor4f(234 / 255F, 241 / 255F, 1F, alpha * 0.92F)
        GL11.glLineWidth(lineWidth(4.2F))
        GL11.glBegin(GL11.GL_LINE_STRIP)
        for (p in 0..end) GL11.glVertex2f(cx + pathX[p] * unit, cy + pathY[p] * unit)
        if (progress < 1F) GL11.glVertex2f(x, y)
        GL11.glEnd()

        if (progress < 1F && end > 2) {
            val tailLen = 54
            val from = max(0, end - tailLen)
            GL11.glLineWidth(lineWidth(11F))
            GL11.glBegin(GL11.GL_LINE_STRIP)
            for (p in from..end) {
                val k = (p - from) / max(1, end - from).toFloat()
                val r = mix(123F, 143F, k) / 255F
                val g = mix(152F, 168F, k) / 255F
                val b = 1F
                GL11.glColor4f(r, g, b, alpha * 0.55F * k)
                GL11.glVertex2f(cx + pathX[p] * unit, cy + pathY[p] * unit)
            }
            GL11.glColor4f(143 / 255F, 168 / 255F, 1F, alpha * 0.55F)
            GL11.glVertex2f(x, y)
            GL11.glEnd()
        }
        if (progress < 1F) {
            radialGradient(
                x, y, 26F, intArrayOf(
                    rgbaF(255, 255, 255, alpha * 0.9F),
                    rgbaF(143, 168, 255, alpha * 0.45F),
                    rgbaF(123, 152, 255, 0F)
                ), floatArrayOf(0F, 0.3F, 1F)
            )
            disc(x, y, 5.2F, 0xFFFFFFFF.toInt(), alpha)
        }
    }

    private fun burst(cx: Float, cy: Float, unit: Float, t: Float) {
        val k = (t - 3.3F) / 1.25F
        if (k <= 0F || k >= 1F || pathX.isEmpty()) return
        val e = 1F - (1F - k) * (1F - k) * (1F - k)
        for (i in 0 until 140) {
            val p = i * PATH / 140
            val sx = pathX[p] * unit
            val sy = pathY[p] * unit
            val angle = Math.atan2(sy.toDouble(), sx.toDouble()) + (rnd(i, 2) - 0.5F) * 0.7
            val d = (42F + 180F * rnd(i, 1)) * e
            val rr2 = 1.2F + 1.6F * rnd(i, 5)
            val a = sin(Math.PI * k).toFloat() * (0.28F + 0.48F * rnd(i, 3))
            val col = if (i % 3 == 0) rgbF(143, 168, 255) else rgbF(235, 242, 255)
            disc(cx + sx + cos(angle).toFloat() * d, cy + sy + sin(angle).toFloat() * d, rr2, col, a)
        }
    }

    private fun brackets(wordLeft: Float, wordWidth: Float, t: Float, idle: Float) {
        if (idle <= 0.01F) return
        val pad = 42F + 6F * sin(t * 2.2).toFloat()
        val left = wordLeft - pad
        val right = wordLeft + wordWidth + pad
        val top = WORD_CY - 104F - pad * 0.32F
        val bottom = WORD_CY + 150F + pad * 0.32F
        val len = 26F * idle
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        GL11.glLineWidth(lineWidth(2.6F))
        GL11.glColor4f(210 / 255F, 224 / 255F, 1F, 0.40F * idle)
        val corners = arrayOf(
            floatArrayOf(left, top, 1F, 1F), floatArrayOf(right, top, -1F, 1F),
            floatArrayOf(right, bottom, -1F, -1F), floatArrayOf(left, bottom, 1F, -1F)
        )
        for (c in corners) {
            GL11.glBegin(GL11.GL_LINE_STRIP)
            GL11.glVertex2f(c[0] + c[2] * len, c[1])
            GL11.glVertex2f(c[0], c[1])
            GL11.glVertex2f(c[0], c[1] + c[3] * len)
            GL11.glEnd()
        }
        val s = ((t - 5.4F) % 4.0F) / 1.4F
        if (t > 5.4F && s < 1F) {
            val ly = top + 14F + (bottom - top - 28F) * standard(s)
            val a = sin(Math.PI * s).toFloat() * idle
            GL11.glLineWidth(lineWidth(2F))
            GL11.glBegin(GL11.GL_LINES)
            GL11.glColor4f(143 / 255F, 168 / 255F, 1F, 0F)
            GL11.glVertex2f(left, ly)
            GL11.glColor4f(143 / 255F, 168 / 255F, 1F, 0.55F * a)
            GL11.glVertex2f((left + right) / 2F, ly)
            GL11.glVertex2f((left + right) / 2F, ly)
            GL11.glColor4f(143 / 255F, 168 / 255F, 1F, 0F)
            GL11.glVertex2f(right, ly)
            GL11.glEnd()
        }
    }

    private fun waitingDust(wordLeft: Float, wordWidth: Float, t: Float, dust: Float) {
        if (dust <= 0.01F) return
        for (i in 0 until 84) {
            val baseAngle = rnd(i, 1) * Math.PI.toFloat() * 2F
            val rx = wordWidth * (0.62F + rnd(i, 2) * 0.62F)
            val ry = 120F + rnd(i, 8) * 200F
            val drift = t * (0.02F + 0.045F * rnd(i, 3)) * (if (rnd(i, 4) > 0.5F) 1F else -1F)
            val ang = baseAngle + drift
            val px = CX + cos(ang.toDouble()).toFloat() * rx
            val py = WORD_CY + sin(ang.toDouble()).toFloat() * ry + sin(t * 0.9F + i * 1.3F).toFloat() * 10F
            val tw = 0.72F + 0.28F * sin(t * 1.8F + i * 1.7F).toFloat()
            val a = dust * (0.10F + 0.28F * rnd(i, 5)) * tw
            val r = 0.9F + 1.9F * rnd(i, 6)
            if (i % 4 == 0) disc(px, py, r, rgbF(143, 168, 255), a * 1.25F)
            else disc(px, py, r, rgbF(225, 235, 255), a)
        }
    }

    private fun drawWordmark(t: Float) {
        val wordLeft = CX - wordWidth / 2F

        var x = wordLeft + ADVANCE[0]
        for (i in 1 until WORD.length) {
            val delay = 3.95F + (i - 1) * 0.06F
            val d = emphasized((t - delay) / 0.75F)
            val rebound = pulse(t, 4.12F + (i - 1) * 0.06F, 0.66F)
            val wave = if (t > 9.8F) pulse((t - 9.8F) % 6.8F, (i - 1) * 0.09F, 0.9F) else 0F
            if (d > 0.005F) {
                val gy = WORD_CY + 44F * (1F - d) - 7F * rebound - 4.5F * wave
                val sc = mix(1.17F, 1F, d) + 0.022F * rebound
                val rot = (if (i % 2 == 0) -5F else 5F) * (1F - d)
                GL11.glPushMatrix()
                GL11.glTranslatef(x + ADVANCE[i] / 2F, gy, 0F)
                GL11.glRotatef(rot, 0F, 0F, 1F)
                GL11.glScalef(sc, sc, 1F)
                drawTextureTinted(
                    LETTER_TEX[i], -GLYPH_CANVAS / 2F, -GLYPH_CANVAS / 2F,
                    GLYPH_CANVAS.toFloat(), GLYPH_CANVAS.toFloat(), d,
                    INK_R / 255F, INK_G / 255F, INK_B / 255F
                )
                GL11.glPopMatrix()
            }
            x += ADVANCE[i]
        }

        val ul = emphasized((t - 4.6F) / 0.8F)
        if (ul > 0.01F) {
            val uy = WORD_CY + 132F
            val pad = 8F
            val w = max(4F, (wordWidth - pad * 2F) * ul)
            fillRRHorizontalGradient(
                wordLeft + pad, uy, w, 4F, 2F, wordLeft, wordLeft + wordWidth,
                intArrayOf(
                    rgbaF(107, 138, 246, 0.50F * ul),
                    rgbaF(169, 189, 255, 0.80F * ul),
                    rgbaF(107, 138, 246, 0.50F * ul)
                ), floatArrayOf(0F, 0.5F, 1F), 1F
            )
            if (t > 5.4F) {
                val s = ((t - 5.4F) % 2.6F) / 1.2F
                if (s < 1F) {
                    val hx = wordLeft + pad + (wordWidth - pad * 2F) * standard(s)
                    val a = sin(Math.PI * s).toFloat()
                    radialGradient(
                        hx, uy + 2F, 34F, intArrayOf(
                            rgbaF(180, 200, 255, a * 0.55F),
                            rgbaF(143, 168, 255, 0F)
                        ), floatArrayOf(0F, 1F)
                    )
                    disc(hx, uy + 2F, 4.4F, 0xFFFFFFFF.toInt(), a * 0.95F)
                }
            }
        }
    }

    private fun drawProgress(t: Float, dt: Float) {
        val appear = if (completing) 1F else emphasized((t - 0.3F) / 0.8F)
        if (appear <= 0.01F) return

        val p: Float
        if (completing) {
            STAGE.complete()
            p = 1F
        } else {
            val local = clamp01((t - 0.55F) / 10.9F)
            p = STAGE.sample(local, System.nanoTime(), dt)
        }

        val status = when {
            p < 0.12F -> "BOOTING CLIENT"
            p < 0.32F -> "INJECTING HOOKS"
            p < 0.68F -> "LOADING MODULES"
            p < 0.84F -> "PREPARING INTERFACE"
            p < 0.995F -> "FINALIZING"
            else -> "READY"
        }

        val left = CX - BAR_W / 2F
        val cy = BAR_Y
        val trackH = BAR_H
        val alpha = appear

        val f15 = font15
        val f12 = font12
        if (f15 != null && f12 != null) {
            f15.draw(status, left, cy - 26F, 3.4F, alpha * 0.62F, 0xC0CEF0, false)
            f15.draw((p * 100F).roundToInt().toString() + "%", left + BAR_W, cy - 26F, 0.6F, alpha * 0.85F, 0xD6E1FF, true)
            f12.drawCentered("OXYGEN CLIENT · MINECRAFT 1.8.9 · FORGE", CX, cy + 52F, 4.6F, alpha * 0.30F, 0xAABAE0)
        }

        fillRR(left, cy - trackH / 2F, BAR_W, trackH, trackH / 2F, 0xFFFFFFFF.toInt(), 0.13F * alpha)

        val span = BAR_W * p
        if (span > 0.5F) {
            fillRRHorizontalGradient(
                left, cy - trackH / 2F, max(trackH, span), trackH, trackH / 2F,
                left, left + BAR_W,
                intArrayOf(rgbF(107, 138, 246), rgbF(143, 168, 255), rgbF(185, 201, 255)),
                floatArrayOf(0F, 0.6F, 1F), alpha
            )
        }
    }

    private val PERIM_X = FloatArray(48)
    private val PERIM_Y = FloatArray(48)

    private fun rrPerimeter(x: Float, y: Float, w: Float, h: Float, r: Float): Int {
        var n = 0
        n = corner(n, x + r, y + r, r, 180F, 270F)
        n = corner(n, x + w - r, y + r, r, 270F, 360F)
        n = corner(n, x + w - r, y + h - r, r, 0F, 90F)
        n = corner(n, x + r, y + h - r, r, 90F, 180F)
        return n
    }

    private fun corner(n: Int, cx: Float, cy: Float, r: Float, from: Float, to: Float): Int {
        var idx = n
        for (i in 0..10) {
            val a = Math.toRadians((from + (to - from) * i / 10.0).toDouble())
            PERIM_X[idx] = cx + cos(a).toFloat() * r
            PERIM_Y[idx] = cy + sin(a).toFloat() * r
            idx++
        }
        return idx
    }

    private fun lineWidth(designWidth: Float): Float = max(1F, designWidth * pxScale)

    private fun glColor(argb: Int, alphaMul: Float) {
        val a = (((argb ushr 24) and 0xFF) / 255F) * alphaMul
        GL11.glColor4f(
            ((argb shr 16) and 0xFF) / 255F, ((argb shr 8) and 0xFF) / 255F,
            (argb and 0xFF) / 255F, max(0F, min(1F, a))
        )
    }

    private fun rgbF(r: Int, g: Int, b: Int): Int = -0x1000000 or (r shl 16) or (g shl 8) or b

    private fun rgbaF(r: Int, g: Int, b: Int, a: Float): Int =
        ((clamp01(a) * 255F + 0.5F).toInt() shl 24) or (r shl 16) or (g shl 8) or b

    private fun lerpColor(a: Int, b: Int, k: Float): Int {
        val aa = (a ushr 24) and 0xFF
        val ar = (a shr 16) and 0xFF
        val ag = (a shr 8) and 0xFF
        val ab = a and 0xFF
        val ba = (b ushr 24) and 0xFF
        val br = (b shr 16) and 0xFF
        val bg = (b shr 8) and 0xFF
        val bb = b and 0xFF
        val ca = clamp255(aa + (ba - aa) * k)
        val cr = clamp255(ar + (br - ar) * k)
        val cg = clamp255(ag + (bg - ag) * k)
        val cb = clamp255(ab + (bb - ab) * k)
        return (ca shl 24) or (cr shl 16) or (cg shl 8) or cb
    }

    private fun clamp255(v: Float): Int {
        val i = (v + 0.5F).toInt()
        return if (i < 0) 0 else if (i > 255) 255 else i
    }

    private fun evalStops(colors: IntArray, stops: FloatArray, uIn: Float): Int {
        val u = clamp01(uIn)
        val n = colors.size
        if (u <= stops[0]) return colors[0]
        for (i in 0 until n - 1) {
            if (u <= stops[i + 1]) {
                val k = (u - stops[i]) / max(1e-5F, stops[i + 1] - stops[i])
                return lerpColor(colors[i], colors[i + 1], k)
            }
        }
        return colors[n - 1]
    }

    private fun fillRR(x: Float, y: Float, w: Float, h: Float, r: Float, argb: Int, alphaMul: Float) {
        if (w <= 0F || h <= 0F) return
        val rr = r.coerceIn(0F, min(w, h) / 2F)
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        val n = rrPerimeter(x, y, w, h, rr)
        GL11.glBegin(GL11.GL_TRIANGLE_FAN)
        GL11.glVertex2f(x + w / 2F, y + h / 2F)
        for (i in 0 until n) GL11.glVertex2f(PERIM_X[i], PERIM_Y[i])
        GL11.glEnd()
    }

    private fun strokeRR(x: Float, y: Float, w: Float, h: Float, r: Float, argb: Int, alphaMul: Float, lw: Float) {
        if (w <= 0F || h <= 0F) return
        val rr = r.coerceIn(0F, min(w, h) / 2F)
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        GL11.glLineWidth(lineWidth(lw))
        val n = rrPerimeter(x, y, w, h, rr)
        GL11.glBegin(GL11.GL_LINE_LOOP)
        for (i in 0 until n) GL11.glVertex2f(PERIM_X[i], PERIM_Y[i])
        GL11.glEnd()
    }

    private fun fillRRHorizontalGradient(
        x: Float, y: Float, w: Float, h: Float, r: Float,
        gx0: Float, gx1: Float, colors: IntArray, stops: FloatArray, alphaMul: Float
    ) {
        if (w <= 0F || h <= 0F) return
        val rr = r.coerceIn(0F, min(w, h) / 2F)
        val span = max(1e-4F, gx1 - gx0)
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        val n = rrPerimeter(x, y, w, h, rr)
        GL11.glBegin(GL11.GL_TRIANGLE_FAN)
        glColor(evalStops(colors, stops, (x + w / 2F - gx0) / span), alphaMul)
        GL11.glVertex2f(x + w / 2F, y + h / 2F)
        for (i in 0 until n) {
            glColor(evalStops(colors, stops, (PERIM_X[i] - gx0) / span), alphaMul)
            GL11.glVertex2f(PERIM_X[i], PERIM_Y[i])
        }
        GL11.glEnd()
    }

    private fun disc(cx: Float, cy: Float, r: Float, argb: Int, alphaMul: Float) {
        if (r <= 0F) return
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        val seg = max(10, min(48, (r * pxScale * 0.9F).toInt()))
        GL11.glBegin(GL11.GL_TRIANGLE_FAN)
        GL11.glVertex2f(cx, cy)
        for (i in 0..seg) {
            val a = i * Math.PI * 2 / seg
            GL11.glVertex2f(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r)
        }
        GL11.glEnd()
    }

    private fun circleStroke(cx: Float, cy: Float, r: Float, lw: Float, argb: Int, alphaMul: Float) {
        if (r <= 0F) return
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        GL11.glLineWidth(lineWidth(lw))
        val seg = max(16, min(96, (r * pxScale * 0.9F).toInt()))
        GL11.glBegin(GL11.GL_LINE_LOOP)
        for (i in 0 until seg) {
            val a = i * Math.PI * 2 / seg
            GL11.glVertex2f(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r)
        }
        GL11.glEnd()
    }

    private fun ellipseStroke(cx: Float, cy: Float, rx: Float, ry: Float, lw: Float, argb: Int, alphaMul: Float) {
        if (rx <= 0F || ry <= 0F) return
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        GL11.glLineWidth(lineWidth(lw))
        val seg = max(24, min(96, (max(rx, ry) * pxScale * 0.9F).toInt()))
        GL11.glBegin(GL11.GL_LINE_LOOP)
        for (i in 0 until seg) {
            val a = i * Math.PI * 2 / seg
            GL11.glVertex2f(cx + cos(a).toFloat() * rx, cy + sin(a).toFloat() * ry)
        }
        GL11.glEnd()
    }

    private fun arcStroke(cx: Float, cy: Float, r: Float, degStart: Float, sweep: Float, lw: Float, argb: Int, alphaMul: Float) {
        if (r <= 0F || Math.abs(sweep.toDouble()) < 0.05) return
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        GL11.glLineWidth(lineWidth(lw))
        val steps = 32
        GL11.glBegin(GL11.GL_LINE_STRIP)
        for (i in 0..steps) {
            val a = Math.toRadians((degStart + sweep * i / steps).toDouble())
            GL11.glVertex2f(cx + cos(a).toFloat() * r, cy + sin(a).toFloat() * r)
        }
        GL11.glEnd()
        val s = Math.toRadians(degStart.toDouble())
        val e = Math.toRadians((degStart + sweep).toDouble())
        val cap = lw / 2F
        disc(cx + cos(s).toFloat() * r, cy + sin(s).toFloat() * r, cap, argb, alphaMul)
        disc(cx + cos(e).toFloat() * r, cy + sin(e).toFloat() * r, cap, argb, alphaMul)
    }

    private fun line(x1: Float, y1: Float, x2: Float, y2: Float, lw: Float, argb: Int, alphaMul: Float) {
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        glColor(argb, alphaMul)
        GL11.glLineWidth(lineWidth(lw))
        GL11.glBegin(GL11.GL_LINES)
        GL11.glVertex2f(x1, y1)
        GL11.glVertex2f(x2, y2)
        GL11.glEnd()
    }

    private fun radialGradient(cx: Float, cy: Float, radius: Float, colors: IntArray, stops: FloatArray) {
        if (radius <= 0F) return
        GL11.glDisable(GL11.GL_TEXTURE_2D)
        val rings = 48
        val seg = max(20, min(64, (radius * pxScale / 12F).toInt()))
        val cosT = FloatArray(seg + 1)
        val sinT = FloatArray(seg + 1)
        for (s in 0..seg) {
            val a = s * Math.PI * 2 / seg
            cosT[s] = cos(a).toFloat()
            sinT[s] = sin(a).toFloat()
        }
        GL11.glBegin(GL11.GL_QUADS)
        for (k in 0 until rings) {
            val r0 = radius * k / rings
            val r1 = radius * (k + 1) / rings
            val c0 = evalStops(colors, stops, k / rings.toFloat())
            val c1 = evalStops(colors, stops, (k + 1) / rings.toFloat())
            for (s in 0 until seg) {
                glColor(c0, 1F)
                GL11.glVertex2f(cx + cosT[s] * r0, cy + sinT[s] * r0)
                GL11.glVertex2f(cx + cosT[s + 1] * r0, cy + sinT[s + 1] * r0)
                glColor(c1, 1F)
                GL11.glVertex2f(cx + cosT[s + 1] * r1, cy + sinT[s + 1] * r1)
                GL11.glVertex2f(cx + cosT[s] * r1, cy + sinT[s] * r1)
            }
        }
        GL11.glEnd()
    }

    @JvmStatic
    internal fun drawTextureTinted(tex: Int, x: Float, y: Float, w: Float, h: Float, alpha: Float, cr: Float, cg: Float, cb: Float) {
        if (tex == 0 || alpha <= 0.003F) return
        GL11.glEnable(GL11.GL_TEXTURE_2D)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, tex)
        GL11.glColor4f(cr, cg, cb, alpha.coerceIn(0F, 1F))
        GL11.glBegin(GL11.GL_QUADS)
        GL11.glTexCoord2f(0F, 0F); GL11.glVertex2f(x, y)
        GL11.glTexCoord2f(0F, 1F); GL11.glVertex2f(x, y + h)
        GL11.glTexCoord2f(1F, 1F); GL11.glVertex2f(x + w, y + h)
        GL11.glTexCoord2f(1F, 0F); GL11.glVertex2f(x + w, y)
        GL11.glEnd()
        GL11.glDisable(GL11.GL_TEXTURE_2D)
    }

    @JvmStatic
    internal fun uploadTexture(image: BufferedImage, repeat: Boolean): Int {
        val id = GL11.glGenTextures()
        val w = image.width
        val h = image.height
        val bytes = BufferUtils.createByteBuffer(w * h * 4)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = image.getRGB(x, y)
                bytes.put((c shr 16).toByte()).put((c shr 8).toByte()).put(c.toByte()).put((c shr 24).toByte())
            }
        }
        bytes.flip()
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
        val wrap = if (repeat) GL11.GL_REPEAT else GL12.GL_CLAMP_TO_EDGE
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, wrap)
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, wrap)
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes)
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0)
        return id
    }

    @JvmStatic
    internal fun deleteTexture(id: Int) {
        if (id == 0) return
        try {
            GL11.glDeleteTextures(id)
        } catch (ignored: Throwable) {
        }
    }

    private fun deleteAllTextures() {
        if (!initialized || failed) return
        if (Display.isCreated()) {
            try {
                deleteTexture(glyphTex)
                deleteTexture(grainTex)
                for (i in LETTER_TEX.indices) {
                    deleteTexture(LETTER_TEX[i])
                    LETTER_TEX[i] = 0
                }
                font15?.dispose()
                font12?.dispose()
                font15 = null
                font12 = null
            } catch (ignored: Throwable) {
            }
        }
        glyphTex = 0
        grainTex = 0
        initialized = false
    }

    private fun quality(g: Graphics2D) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
    }

    private fun clamp01(v: Float): Float = if (v < 0F) 0F else if (v > 1F) 1F else v

    private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smooth(tIn: Float): Float {
        val t = clamp01(tIn)
        return t * t * (3F - 2F * t)
    }

    private fun cubic(u: Float, p1: Float, p2: Float): Float {
        val v = 1F - u
        return 3F * v * v * u * p1 + 3F * v * u * u * p2 + u * u * u
    }

    private fun bezier(tIn: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val t = clamp01(tIn)
        if (t <= 0F || t >= 1F) return t
        var lo = 0F
        var hi = 1F
        var u = t
        for (i in 0 until 22) {
            u = (lo + hi) / 2F
            if (cubic(u, x1, x2) < t) lo = u else hi = u
        }
        return cubic(u, y1, y2)
    }

    private fun emphasized(t: Float): Float = bezier(t, 0.05F, 0.7F, 0.1F, 1.0F)

    private fun standard(t: Float): Float = bezier(t, 0.2F, 0.0F, 0.0F, 1.0F)

    private fun pulse(t: Float, at: Float, length: Float): Float {
        val k = (t - at) / length
        return if (k <= 0F || k >= 1F) 0F else sin(Math.PI * k).toFloat()
    }

    private fun rnd(i: Int, salt: Int): Float {
        var h = (i * 0x9E3779B1.toInt()) xor (salt * 0x85EBCA77.toInt())
        h = h xor (h ushr 15)
        h *= 0x2C1B3C6D
        h = h xor (h ushr 12)
        h *= 0x297A2D39
        h = h xor (h ushr 15)
        return (h ushr 8) / 16777216F
    }
}
