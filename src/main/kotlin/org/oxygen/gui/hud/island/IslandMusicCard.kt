package org.oxygen.gui.hud.island

import org.lwjgl.BufferUtils
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL12
import org.oxygen.gui.hud.HudSpace
import org.oxygen.gui.icons.OxygenIcons
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min

/**
 * Epsilon Island now-playing card, compact edition: a 42 px full-capsule matching the scaffold card,
 * with a 28 px album-cover slot (SMTC thumbnail when the source app exposes one, otherwise the
 * gradient + music glyph fallback), single-line title (scrolling marquee when it overflows) and a
 * merged "artist · source" subtitle.
 */
class IslandMusicCard : IslandCard(1) {

    private var frame: IslandMusicService.Track? = null
    private var marqueeKey = ""
    private var marqueeStartNs = 0L
    private var coverTexture = 0
    private var coverKey = ""

    override fun onDeactivated() {
        frame = null
        marqueeKey = ""
    }

    fun prepare(space: HudSpace, deltaMs: Float, track: IslandMusicService.Track, screenWidth: Float) {
        frame = track
        syncCover(track.key)
        if (track.key != marqueeKey) {
            marqueeKey = track.key
            marqueeStartNs = System.nanoTime()
        }
        val sourceName = sourceName(track)
        val artist = track.artist.trim()
        val titleWidth = space.textWidth(track.title, TITLE_FONT)
        val subtitleWidth = if (artist.isEmpty()) {
            space.textWidth(sourceName, SUB_FONT)
        } else {
            space.textWidth(artist, SUB_FONT) + SUB_SEP_GAP * 2f +
                space.textWidth(SUB_SEP, SUB_FONT) + space.textWidth(sourceName, SUB_FONT)
        }
        val desiredContent = max(titleWidth, subtitleWidth)
            .coerceIn(CONTENT_MIN, CONTENT_MAX)
        val maxWidth = max(MIN_WIDTH, minOf(MAX_WIDTH, screenWidth))
        targetWidth = (PAD_L + COVER_SIZE + COVER_GAP + desiredContent + PAD_R)
            .coerceIn(MIN_WIDTH, maxWidth)
        targetHeight = CARD_H
        targetRadius = CARD_RADIUS
    }

    override fun draw(draw: IslandDraw, width: Float, height: Float, alpha: Float) {
        val track = frame ?: return
        val coverY = (height - COVER_SIZE) * 0.5f
        drawCover(draw, coverY, alpha)

        val sourceName = sourceName(track)
        val artist = track.artist.trim()
        val textX = PAD_L + COVER_SIZE + COVER_GAP
        val contentRight = width - PAD_R
        val titleViewport = max(1f, contentRight - textX)

        val titleH = draw.textHeight(TITLE_FONT)
        val subH = draw.textHeight(SUB_FONT)
        val blockH = titleH + TEXT_LINE_GAP + subH
        val titleTop = coverY + (COVER_SIZE - blockH) * 0.5f
        val subTop = titleTop + titleH + TEXT_LINE_GAP

        drawMarquee(
            draw, track.title, textX, titleTop, titleViewport, TITLE_FONT,
            islandAlpha(IslandPalette.TEXT_PRIMARY, alpha)
        )
        drawSubtitle(draw, textX, subTop, contentRight, artist, sourceName, alpha)
    }

    private fun drawCover(draw: IslandDraw, coverY: Float, alpha: Float) {
        if (coverTexture != 0) {
            // Renderer2D pads textured quads by its 2.5-unit AA margin without remapping UVs, so
            // expand the UVs to keep the whole cover framed inside the rounded shape bounds.
            val uvPad = TEXTURE_QUAD_MARGIN / draw.vs(COVER_SIZE)
            draw.texture(
                coverTexture, PAD_L, coverY, COVER_SIZE, COVER_SIZE, COVER_RADIUS,
                -uvPad, -uvPad, 1f + uvPad, 1f + uvPad, islandAlpha(0xFFFFFFFF.toInt(), alpha)
            )
        } else {
            draw.horizontalGradient(
                PAD_L, coverY, COVER_SIZE, COVER_SIZE, COVER_RADIUS,
                islandAlpha(0xFF443A60.toInt(), alpha),
                islandAlpha(0xFF30486C.toInt(), alpha)
            )
            val iconSize = FALLBACK_ICON_SIZE
            val iconW = draw.iconWidth(iconSize, MUSIC_ICON)
            val iconH = draw.iconHeight(iconSize)
            draw.text(
                iconSize, MUSIC_ICON,
                PAD_L + (COVER_SIZE - iconW) * 0.5f,
                coverY + (COVER_SIZE - iconH) * 0.5f,
                islandAlpha(IslandPalette.TEXT_PRIMARY, alpha),
                font = OxygenIcons.FONT
            )
        }
        draw.outline(
            PAD_L, coverY, COVER_SIZE, COVER_SIZE, COVER_RADIUS, 0.75f,
            islandAlpha(IslandPalette.OUTLINE, alpha)
        )
    }

    // ---- album artwork (GL upload happens here on the client render thread) ----

    private fun syncCover(trackKey: String) {
        val art = IslandMusicService.artwork?.takeIf { it.key == trackKey }
        val key = art?.key ?: ""
        if (key == coverKey) return
        releaseCover()
        coverKey = key
        if (art != null) {
            coverTexture = uploadCover(decodeCover(art.bytes))
        }
    }

    private fun releaseCover() {
        val old = coverTexture
        coverTexture = 0
        if (old != 0) runCatching { GL11.glDeleteTextures(old) }
    }

    /** Center-crops the thumbnail to a square and downsamples it to the tiny on-screen cover size. */
    private fun decodeCover(bytes: ByteArray): BufferedImage? {
        val source = try {
            ImageIO.read(ByteArrayInputStream(bytes))
        } catch (_: Throwable) {
            null
        } ?: return null
        if (source.width <= 1 || source.height <= 1) return null
        val side = min(source.width, source.height)
        val sx = (source.width - side) / 2
        val sy = (source.height - side) / 2
        val out = BufferedImage(COVER_TEXTURE_SIZE, COVER_TEXTURE_SIZE, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            g.drawImage(
                source, 0, 0, COVER_TEXTURE_SIZE, COVER_TEXTURE_SIZE,
                sx, sy, sx + side, sy + side, null
            )
        } finally {
            g.dispose()
        }
        return out
    }

    private fun uploadCover(image: BufferedImage?): Int {
        if (image == null) return 0
        val w = image.width
        val h = image.height
        val pixels = BufferUtils.createByteBuffer(w * h * 4)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val argb = image.getRGB(x, y)
                pixels.put((argb shr 16).toByte())
                    .put((argb shr 8).toByte())
                    .put(argb.toByte())
                    .put((argb ushr 24).toByte())
            }
        }
        pixels.flip()
        var id = 0
        try {
            id = GL11.glGenTextures()
            if (id == 0) return 0
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, id)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE)
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE)
            GL11.glTexImage2D(
                GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, w, h, 0,
                GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels
            )
        } catch (_: Throwable) {
            if (id != 0) runCatching { GL11.glDeleteTextures(id) }
            id = 0
        } finally {
            runCatching { GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0) }
        }
        return id
    }

    // ---- text ----

    private fun drawMarquee(
        draw: IslandDraw,
        text: String,
        x: Float,
        top: Float,
        viewportWidth: Float,
        size: Float,
        color: Int
    ) {
        if (text.isEmpty() || (color ushr 24) == 0) return
        val width = draw.textWidth(size, text)
        if (width <= viewportWidth) {
            draw.text(size, text, x, top, color)
            return
        }
        val seconds = (System.nanoTime() - marqueeStartNs).coerceAtLeast(0L) / 1_000_000_000.0
        val cycle = width + MARQUEE_GAP
        val offset = -(((seconds - MARQUEE_HOLD_SECONDS).coerceAtLeast(0.0) * MARQUEE_SPEED) % cycle).toFloat()
        draw.withClip(x, top - 1f, viewportWidth, draw.textHeight(size) + 2f) {
            draw.text(size, text, x + offset, top, color)
            draw.text(size, text, x + offset + cycle, top, color)
        }
    }

    /** Clips [text] to [maxWidth], appending an ellipsis when it overflows. */
    private fun ellipsize(draw: IslandDraw, text: String, size: Float, maxWidth: Float): String {
        if (text.isEmpty() || draw.textWidth(size, text) <= maxWidth) return text
        val ellipsis = "…"
        if (draw.textWidth(size, ellipsis) > maxWidth) return ""
        val ends = ArrayList<Int>(text.length)
        var index = 0
        while (index < text.length) {
            index = text.offsetByCodePoints(index, 1)
            ends.add(index)
        }
        var lo = 0
        var hi = ends.size - 1
        var best = ""
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val candidate = text.substring(0, ends[mid]).trimEnd() + ellipsis
            if (draw.textWidth(size, candidate) <= maxWidth) {
                best = candidate
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return best.ifEmpty { ellipsis }
    }

    private fun drawSubtitle(
        draw: IslandDraw,
        textX: Float,
        top: Float,
        right: Float,
        artist: String,
        sourceName: String,
        alpha: Float
    ) {
        val available = max(1f, right - textX)
        val textH = draw.textHeight(SUB_FONT)
        val sourceColor = islandAlpha(IslandPalette.TEXT_MUTED, alpha)
        if (artist.isEmpty()) {
            val clipped = ellipsize(draw, sourceName, SUB_FONT, available)
            draw.withClip(textX, top - 1f, available, textH + 2f) {
                draw.text(SUB_FONT, clipped, textX, top, sourceColor)
            }
            return
        }
        val artistColor = islandAlpha(IslandPalette.TEXT_SECONDARY, alpha)
        val sepColor = islandAlpha(IslandPalette.TEXT_MUTED, alpha * 0.62f)
        val artistW = draw.textWidth(SUB_FONT, artist)
        val sepW = draw.textWidth(SUB_FONT, SUB_SEP)
        val sourceW = draw.textWidth(SUB_FONT, sourceName)
        val fullW = artistW + SUB_SEP_GAP * 2f + sepW + sourceW
        if (fullW <= available) {
            draw.text(SUB_FONT, artist, textX, top, artistColor)
            val sepX = textX + artistW + SUB_SEP_GAP
            draw.text(SUB_FONT, SUB_SEP, sepX, top, sepColor)
            draw.text(SUB_FONT, sourceName, sepX + sepW + SUB_SEP_GAP, top, sourceColor)
            return
        }
        // Keep the trailing source app readable and ellipsize the artist instead.
        val artistSpace = available - (SUB_SEP_GAP * 2f + sepW + sourceW)
        if (artistSpace >= SUB_MIN_ARTIST_WIDTH) {
            val clipped = ellipsize(draw, artist, SUB_FONT, artistSpace)
            val clippedW = draw.textWidth(SUB_FONT, clipped)
            draw.text(SUB_FONT, clipped, textX, top, artistColor)
            val sepX = textX + clippedW + SUB_SEP_GAP
            draw.text(SUB_FONT, SUB_SEP, sepX, top, sepColor)
            val sourceX = sepX + sepW + SUB_SEP_GAP
            draw.withClip(sourceX, top - 1f, max(1f, right - sourceX), textH + 2f) {
                draw.text(SUB_FONT, sourceName, sourceX, top, sourceColor)
            }
        } else {
            val combined = "$artist $SUB_SEP $sourceName"
            val clipped = ellipsize(draw, combined, SUB_FONT, available)
            draw.withClip(textX, top - 1f, available, textH + 2f) {
                draw.text(SUB_FONT, clipped, textX, top, artistColor)
            }
        }
    }

    private fun sourceName(track: IslandMusicService.Track): String {
        val stripped = track.sourceName
        if (stripped.isNotBlank()) return stripped
        if (track.source.isNotBlank()) return track.source
        return "Unknown"
    }

    private companion object {
        private const val PAD_L = 7f
        private const val PAD_R = 11f
        private const val CARD_H = 42f
        private const val CARD_RADIUS = 21f
        private const val COVER_SIZE = 28f
        private const val COVER_RADIUS = 9f
        private const val COVER_GAP = 8f
        private const val CONTENT_MIN = 72f
        private const val CONTENT_MAX = 190f
        private const val MIN_WIDTH = 126f
        private const val MAX_WIDTH = 244f
        // TextBridge/OFontRenderer renders nominal logical font px at half the glyph size
        // (OxygenFont NOMINAL_RATIO = 0.5), so sizes are doubled here to make the on-screen
        // proportions match the 12.5 / 9.5 px design tokens.
        private const val TITLE_FONT = 25f
        private const val SUB_FONT = 19f
        private const val TEXT_LINE_GAP = 1f
        private const val SUB_SEP = "\u00B7"
        private const val SUB_SEP_GAP = 3f
        private const val SUB_MIN_ARTIST_WIDTH = 18f
        private const val MARQUEE_SPEED = 22.0
        private const val MARQUEE_HOLD_SECONDS = 1.25
        private const val MARQUEE_GAP = 28f
        private const val FALLBACK_ICON_SIZE = 28f
        private const val MUSIC_ICON = "\ue405"
        private const val COVER_TEXTURE_SIZE = 128
        private const val TEXTURE_QUAD_MARGIN = 2.5f
    }
}
