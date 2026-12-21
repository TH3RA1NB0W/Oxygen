package org.oxygen.gui.hud

import net.minecraft.client.gui.ScaledResolution
import net.minecraft.client.renderer.GlStateManager
import net.minecraft.client.resources.I18n
import net.minecraft.potion.Potion
import net.minecraft.util.ResourceLocation
import org.lwjgl.opengl.GL11
import org.oxygen.Oxygen
import org.oxygen.gui.clickgui.flat.FlatUi
import org.oxygen.gui.font.OFontRenderer
import org.oxygen.module.modules.client.HUD
import org.oxygen.utils.MinecraftWrapper
import org.oxygen.utils.render.BlurEngine
import kotlin.math.max

class PotionHudElement(private val hud: HUD) : HudElement("potions", "PotionStatus", 0f, 0f) {

    private companion object {
        const val CARD_H = 38f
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
    }

    private data class CardData(
        val name: String,
        val amp: String,
        val duration: String,
        val durationColor: Int,
        val liquidColor: Int,
        val width: Float
    )

    private val flatUi = FlatUi()

    override fun render(sr: ScaledResolution): Boolean {
        if (!hud.potionStatus && !HudManager.editorOpen) {
            setSize(0f, 0f)
            return false
        }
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

        val useBlur = hud.blur && BlurEngine.isAvailable()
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
        val ui = flatUi
        ui.update(sr)
        val s = ui.scale
        if (s <= 0f) return

        GlStateManager.pushMatrix()
        GlStateManager.translate(ui.originX, ui.originY, 0f)
        GlStateManager.scale(s, s, 1f)
        GlStateManager.disableDepth()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        try {
            for (i in cards.indices) {
                val card = cards[i]
                val cx = x + (totalW - card.width)
                val cy = y + i * (CARD_H + STACK_GAP)
                val vx = ui.toVirtualX(cx)
                val vy = ui.toVirtualY(cy)
                val vw = card.width / s
                val vh = CARD_H / s
                val radius = RADIUS / s

                if (!blurred[i]) {
                    ui.drawRoundedRect(vx, vy, vw, vh, radius, BG_SOLID)
                }
                ui.drawRoundedOutline(vx, vy, vw, vh, radius, BORDER, 1f / s)

                val slotV = ICON_SLOT / s
                val sx = vx + PAD_L / s
                val sy = vy + (CARD_H - ICON_SLOT) / 2f / s
                val slotRadius = ICON_RADIUS / s
                ui.drawRoundedRect(sx, sy, slotV, slotV, slotRadius, SLOT_BG)
                ui.drawRoundedOutline(sx, sy, slotV, slotV, slotRadius, SLOT_BORDER, 1f / s)

                val iconV = ICON_DRAW / s
                val ix = sx + (slotV - iconV) / 2f
                val iy = sy + (slotV - iconV) / 2f
                drawPotionIcon(ix, iy, iconV, card.liquidColor)
            }
        } finally {
            ui.clearScissor()
            GlStateManager.color(1f, 1f, 1f, 1f)
            GlStateManager.enableDepth()
            GlStateManager.popMatrix()
        }
    }

    private fun drawPotionIcon(x: Float, y: Float, size: Float, liquidColor: Int) {
        val hadTexture = GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
        GlStateManager.enableTexture2D()
        GlStateManager.enableBlend()
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0)
        try {
            GlStateManager.color(1f, 1f, 1f, 1f)
            mc.textureManager.bindTexture(BOTTLE_TEXTURE)
            drawIconQuad(x, y, size)

            val rgb = if (liquidColor == 0) FALLBACK_LIQUID else liquidColor
            GlStateManager.color(
                ((rgb shr 16) and 0xFF) / 255f,
                ((rgb shr 8) and 0xFF) / 255f,
                (rgb and 0xFF) / 255f,
                1f
            )
            mc.textureManager.bindTexture(OVERLAY_TEXTURE)
            drawIconQuad(x, y, size)
        } finally {
            GlStateManager.color(1f, 1f, 1f, 1f)
            if (!hadTexture) {
                GlStateManager.disableTexture2D()
            }
        }
    }

    private fun drawIconQuad(x: Float, y: Float, size: Float) {
        GL11.glBegin(GL11.GL_QUADS)
        GL11.glTexCoord2f(0f, 0f); GL11.glVertex2f(x, y)
        GL11.glTexCoord2f(0f, 1f); GL11.glVertex2f(x, y + size)
        GL11.glTexCoord2f(1f, 1f); GL11.glVertex2f(x + size, y + size)
        GL11.glTexCoord2f(1f, 0f); GL11.glVertex2f(x + size, y)
        GL11.glEnd()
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
