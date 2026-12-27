package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.resources.I18n
import net.minecraft.potion.Potion
import net.minecraft.util.ResourceLocation
import org.oxygen.Oxygen
import org.oxygen.graphics.compose.VirtualCanvas
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.text.OFontRenderer
import org.oxygen.gui.hud.HudElement
import org.oxygen.managers.HudManager
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.graphics.effects.BlurEngine
import kotlin.math.max

object PotionHudElement : HudElement("potions", "PotionStatus", 0f, 0f) {

    private const val CARD_H = 38f
        const val RADIUS = 9f
        const val PAD_L = 6f
        const val PAD_R = 10f
        const val ICON_SLOT = 24f
        const val ICON_RADIUS = 7f
        const val ICON_DRAW = 18f
        const val GAP = 7f
        const val CONTENT_MAX = 112f
        const val STACK_GAP = 6f

        const val NAME_FONT = 15
        const val AMP_FONT = 11
        const val DUR_FONT = 11
        const val AMP_GAP = 3f
        const val LINE_GAP = 2f

        const val BG_BLUR = 0xAD252229.toInt()
        const val BG_SOLID = 0xED252229.toInt()
        const val BORDER = 0x1AFFFFFF
        const val SLOT_BG = 0x0CFFFFFF
        const val SLOT_BORDER = 0x13FFFFFF

        const val TEXT_NAME = 0xFFECECF1.toInt()
        const val TEXT_AMP = 0xFF93AAFF.toInt()
        const val TEXT_DUR = 0xFFA7ADBA.toInt()
        const val TEXT_DUR_WARN = 0xFFF0C36A.toInt()
        const val TEXT_DUR_DANGER = 0xFFFF7B7B.toInt()

        const val FALLBACK_LIQUID = 0x385DC6

    private val BOTTLE_TEXTURE = ResourceLocation("textures/items/potion_bottle_drinkable.png")
    private val OVERLAY_TEXTURE = ResourceLocation("textures/items/potion_overlay.png")

    private data class CardData(
        val name: String,
        val amp: String,
        val duration: String,
        val durationColor: Int,
        val liquidColor: Int,
        val width: Float
    )

    private val canvas = Canvas2D()

    override fun render(sr: ScaledResolution): Boolean {
        val player = MinecraftWrapper.player
        val cards = ArrayList<CardData>()
        if (player != null) {
            val effects = player.activePotionEffects
            if (effects != null) {
                for (effect in effects) {
                    val potion = Potion.potionTypes[effect.potionID] ?: continue
                    val rawName = I18n.format(potion.name, arrayOfNulls<Any>(0))
                    val amp = when (effect.amplifier) {
                        1 -> "II"
                        2 -> "III"
                        3 -> "IV"
                        else -> ""
                    }
                    val duration = Potion.getDurationString(effect)
                    val durationColor = when {
                        effect.duration <= 300 -> TEXT_DUR_DANGER
                        effect.duration <= 600 -> TEXT_DUR_WARN
                        else -> TEXT_DUR
                    }
                    cards.add(makeCard(rawName, amp, duration, durationColor, potion.liquidColor))
                }
            }
        }

        if (cards.isEmpty()) {
            if (!HudManager.editorOpen) {
                setSize(0f, 0f)
                return false
            }
            cards.add(
                makeCard(
                    I18n.format("potion.regeneration", arrayOfNulls<Any>(0)),
                    "II",
                    "1:23",
                    TEXT_DUR,
                    Potion.regeneration.liquidColor
                )
            )
        }

        val totalW = cards.maxOf { it.width }
        val totalH = cards.size * CARD_H + (cards.size - 1) * STACK_GAP
        setSize(totalW, totalH)
        if (!placed) {
            placeDefault(
                (sr.scaledWidth - totalW - 4f).coerceAtLeast(0f),
                (sr.scaledHeight - totalH - 60f).coerceAtLeast(0f),
                sr
            )
        } else {
            updatePosition(sr)
        }

        val useBlur = HudManager.blur && BlurEngine.isAvailable()
        val blurred = BooleanArray(cards.size)
        if (useBlur) {
            for (i in cards.indices) {
                val card = cards[i]
                val cx = x + (totalW - card.width)
                val cy = y + i * (CARD_H + STACK_GAP)
                blurred[i] = try {
                    BlurEngine.panel(cx, cy, card.width, CARD_H)
                        .round(RADIUS)
                        .tint(BG_BLUR)
                        .noGlow()
                        .draw()
                } catch (_: Throwable) {
                    false
                }
            }
        }

        drawCardShapes(sr, cards, totalW, blurred)
        drawTexts(cards, totalW)
        return true
    }

    private fun makeCard(rawName: String, amp: String, duration: String, durationColor: Int, liquidColor: Int): CardData {
        val nameFont = Oxygen.fontmanager.font(NAME_FONT)
        val ampFont = Oxygen.fontmanager.font(AMP_FONT)
        val durFont = Oxygen.fontmanager.font(DUR_FONT)

        val ampW = if (amp.isEmpty()) 0f else ampFont.getStringWidth(amp).toFloat() + AMP_GAP
        val nameMax = (CONTENT_MAX - ampW).coerceAtLeast(1f)
        val name = fitText(nameFont, rawName, nameMax)
        val nameW = nameFont.getStringWidth(name).toFloat() + ampW
        val durW = durFont.getStringWidth(duration).toFloat()
        val contentW = max(nameW, durW).coerceAtMost(CONTENT_MAX)
        val width = PAD_L + ICON_SLOT + GAP + contentW + PAD_R
        return CardData(name, amp, duration, durationColor, liquidColor, width)
    }

    private fun drawCardShapes(sr: ScaledResolution, cards: List<CardData>, totalW: Float, blurred: BooleanArray) {
        val t = VirtualCanvas.transform(sr)
        val s = t.scale
        if (s <= 0f) return
        val bottleId = textureId(BOTTLE_TEXTURE)
        val overlayId = textureId(OVERLAY_TEXTURE)
        if (bottleId == 0) return

        canvas.begin(sr)
        try {
            for (i in cards.indices) {
                val card = cards[i]
                val cx = x + (totalW - card.width)
                val cy = y + i * (CARD_H + STACK_GAP)
                val vx = (cx - t.originX) / s
                val vy = (cy - t.originY) / s
                val vw = card.width / s
                val vh = CARD_H / s
                val radius = RADIUS / s

                if (!blurred[i]) {
                    canvas.roundRect(vx, vy, vw, vh, radius, BG_SOLID)
                }
                canvas.outline(vx, vy, vw, vh, radius, BORDER, 1f / s)

                val slotV = ICON_SLOT / s
                val sx = vx + PAD_L / s
                val sy = vy + (CARD_H - ICON_SLOT) / 2f / s
                val slotRadius = ICON_RADIUS / s
                canvas.roundRect(sx, sy, slotV, slotV, slotRadius, SLOT_BG)
                canvas.outline(sx, sy, slotV, slotV, slotRadius, SLOT_BORDER, 1f / s)

                val iconV = ICON_DRAW / s
                val ix = sx + (slotV - iconV) / 2f
                val iy = sy + (slotV - iconV) / 2f
                drawPotionIcon(canvas, ix, iy, iconV, card.liquidColor, bottleId, overlayId)
            }
            canvas.flush()
        } finally {
            canvas.end()
        }
    }

    private fun textureId(rl: net.minecraft.util.ResourceLocation): Int = try {
        mc.textureManager.bindTexture(rl)
        mc.textureManager.getTexture(rl)?.glTextureId ?: 0
    } catch (_: Throwable) {
        0
    }

    private fun drawPotionIcon(
        canvas: Canvas2D, x: Float, y: Float, size: Float, liquidColor: Int,
        bottleId: Int, overlayId: Int
    ) {
        canvas.texture(x, y, size, size, 0f, 0f, 0f, 1f, 1f, bottleId, 0xFFFFFFFF.toInt())
        val rgb = if (liquidColor == 0) FALLBACK_LIQUID else liquidColor
        canvas.texture(x, y, size, size, 0f, 0f, 0f, 1f, 1f, overlayId, 0xFF000000.toInt() or (rgb and 0xFFFFFF))
    }

    private fun drawTexts(cards: List<CardData>, totalW: Float) {
        val nameFont = Oxygen.fontmanager.font(NAME_FONT)
        val ampFont = Oxygen.fontmanager.font(AMP_FONT)
        val durFont = Oxygen.fontmanager.font(DUR_FONT)
        val nameH = nameFont.getHeight().toFloat()
        val durH = durFont.getHeight().toFloat()
        val contentH = nameH + LINE_GAP + durH

        GlStateManager.enableBlend()
        GlStateManager.color(1f, 1f, 1f, 1f)
        for (i in cards.indices) {
            val card = cards[i]
            val cx = x + (totalW - card.width)
            val cy = y + i * (CARD_H + STACK_GAP)
            val tx = cx + PAD_L + ICON_SLOT + GAP
            val top = cy + (CARD_H - contentH) / 2f

            nameFont.drawString(card.name, tx, top, TEXT_NAME)
            if (card.amp.isNotEmpty()) {
                val nameW = nameFont.getStringWidth(card.name).toFloat()
                ampFont.drawString(card.amp, tx + nameW + AMP_GAP, top + (nameH - ampFont.getHeight()) / 2f, TEXT_AMP)
            }
            durFont.drawString(card.duration, tx, top + nameH + LINE_GAP, card.durationColor)
            GlStateManager.color(1f, 1f, 1f, 1f)
        }
    }

    private fun fitText(font: OFontRenderer, text: String, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return ""
        if (font.getStringWidth(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisW = font.getStringWidth(ellipsis).toFloat()
        if (ellipsisW >= maxWidth) return ellipsis
        val builder = StringBuilder()
        var width = 0f
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            val glyph = String(Character.toChars(cp))
            val glyphW = font.getStringWidth(glyph).toFloat()
            if (width + glyphW + ellipsisW > maxWidth) break
            builder.append(glyph)
            width += glyphW
            index += Character.charCount(cp)
        }
        return builder.append(ellipsis).toString()
    }
}
