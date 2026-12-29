package org.oxygen.gui.hud.elements

import org.oxygen.utils.MinecraftWrapper

import org.oxygen.Oxygen
import org.oxygen.module.modules.combat.KillAura
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.managers.HudManager
import org.oxygen.gui.hud.HudEditorScreen
import net.minecraft.client.entity.AbstractClientPlayer
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.entity.EntityLivingBase
import net.minecraft.util.ResourceLocation
import net.minecraft.util.Vec3
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render3d.WorldToScreen
import org.oxygen.gui.hud.HudSpace
import java.awt.Color
import java.util.Locale
import java.util.Random
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class TargetHudRenderer(private val hud: TargetHudElement) {

    companion object {
        private const val PAD_L = 6f
        private const val PAD_R = 7f
        private const val AVATAR = 30f
        private const val AVATAR_RADIUS = 10f
        private const val AVATAR_Y = 6f
        private const val AVATAR_CENTER = PAD_L + AVATAR / 2f
        private const val GAP = 7f
        private const val CONTENT_X = PAD_L + AVATAR + GAP
        private const val CONTENT_MIN = 68f
        private const val CONTENT_MAX = 112f
        private const val HEIGHT = 42f
        private const val RADIUS = 13f
        private const val BAR_H = 5f
        private const val BAR_GAP = 3f
        private const val HP_GAP = 1f
        private const val BODY_GAP = 6f
        private const val EDGE = 8f
        private const val MIN_CARD_WIDTH = PAD_L + AVATAR + GAP + CONTENT_MIN + PAD_R
        private const val BLUR_COVERAGE = 0.68f
        private const val OFF_SCREEN_MARGIN = 28f
        private const val SWITCH_HOLD_MS = 160L
        private const val HIT_SHRINK = 0.16f
        private const val BURST_PER_HIT = 6.9f
        private const val FONT_NAME = 13
        private const val FONT_HP = 10
        private const val FONT_HP_SUFFIX = 7
        private const val HP_SUFFIX_GAP = 2f
        private const val ALIGN_LEFT = 0
        private const val ALIGN_CENTER = 1
        private const val ALIGN_RIGHT = 2

        private val PRIMARY = Color(255, 255, 255)
        private val SECONDARY_CONTAINER = Color(25, 25, 25)
        private val ON_SECONDARY_CONTAINER = Color(0xE9, 0xDD, 0xFF)
        private val TERTIARY = Color(0xE2, 0x9B, 0xB2)
        private val ERROR = Color(0xFF, 0xB3, 0xAA)
        private val ON_SURFACE = Color(0xE6, 0xE1, 0xE7)
        private val HP_SUFFIX = Color(0xB7, 0xB1, 0xC2)
        private val SURFACE_CONTAINER_HIGH = Color(0x25, 0x22, 0x29)
        private val SURFACE_CONTAINER_HIGHEST = Color(0x2E, 0x2B, 0x32)

        private val HIT_RED = Color(0xFF, 0x4B, 0x4B)
    }

    private val mc: net.minecraft.client.Minecraft by lazy { net.minecraft.client.Minecraft.getMinecraft() }

    private fun isHudBlurOn(): Boolean = HudManager.blur

    private val visAnim = Anim(0f)
    private val widthAnim = Anim(MIN_CARD_WIDTH)
    private val contentAnim = Anim(1f)
    private val healthFillAnim = Anim(0f)
    private val healthLagAnim = Anim(0f)
    private val lowHealthAnim = Anim(0f)
    private val particles = TargetHudParticles()
    private val random = Random()

    private var hitPulse = 0f
    private var hitVisual = 0f
    private var lastHurtTime = 0

    private var entity: EntityLivingBase? = null
    private var lostAt = 0L
    private var switchedAt = 0L

    private var cachedName = ""
    private var health = 0f
    private var maxHealth = 20f
    private var absorption = 0f
    private var cachedSkin: ResourceLocation? = null
    private var isPlayerTarget = false

    private var cardX = 0f
    private var cardY = 0f
    private var cardPlaced = false
    private var lastFrameNanos = 0L

    private val projOut = FloatArray(3)
    private val edgeOut = FloatArray(3)
    private val canvas = Canvas2D()
    private var drawSpace: HudSpace? = null
    private var drawScale = 1f
    private var drawOriginX = 0f
    private var drawOriginY = 0f
    private var projX = 0f
    private var projY = 0f
    private var projHalfWidth = 0f
    private var hasProj = false

    private fun updateProjection(target: EntityLivingBase?, partialTicks: Float) {
        if (target == null || !WorldToScreen.valid) {
            hasProj = false
            projHalfWidth = 0f
            return
        }
        val pt = partialTicks.toDouble()
        val px = target.lastTickPosX + (target.posX - target.lastTickPosX) * pt
        val py = target.lastTickPosY + (target.posY - target.lastTickPosY) * pt + target.height.toDouble() * 0.5
        val pz = target.lastTickPosZ + (target.posZ - target.lastTickPosZ) * pt

        var rightX = 0.0
        var rightZ = 0.0
        val view = mc.renderViewEntity
        if (view != null) {
            val look = view.getLook(partialTicks)
            val dot = look.dotProduct(
                Vec3(px - WorldToScreen.viewerX, py - WorldToScreen.viewerY, pz - WorldToScreen.viewerZ)
            )
            if (dot <= 0.1) {
                hasProj = false
                projHalfWidth = 0f
                return
            }
            val horizontal = Math.sqrt(look.xCoord * look.xCoord + look.zCoord * look.zCoord)
            if (horizontal > 1.0E-4) {
                rightX = -look.zCoord / horizontal
                rightZ = look.xCoord / horizontal
            }
        }
        if (!WorldToScreen.projectWorldInto(px, py, pz, projOut)) {
            hasProj = false
            projHalfWidth = 0f
            return
        }
        val sr = ScaledResolution(mc)
        val sx = projOut[0]
        val sy = projOut[1]
        if (sx < -OFF_SCREEN_MARGIN || sx > sr.scaledWidth + OFF_SCREEN_MARGIN
            || sy < -OFF_SCREEN_MARGIN || sy > sr.scaledHeight + OFF_SCREEN_MARGIN
        ) {
            hasProj = false
            projHalfWidth = 0f
            return
        }
        val halfWorld = target.width * 0.5
        val ex = px + rightX * halfWorld
        val ez = pz + rightZ * halfWorld
        var halfW = 0f
        if (WorldToScreen.projectWorldInto(ex, py, ez, edgeOut)) {
            halfW = kotlin.math.abs(edgeOut[0] - sx).toFloat()
        }
        projX = sx
        projY = sy
        projHalfWidth = halfW
        hasProj = true
    }

    fun render(sr: ScaledResolution): Boolean {
        if (!MinecraftWrapper.isInGame) {
            return false
        }
        val now = System.currentTimeMillis()
        val delta = tick()
        val partialTicks = mc.timer.renderPartialTicks
        val scale = hud.scale.toFloat().coerceIn(0.4f, 2.5f)

        val target = resolveTarget()
        if (hud.hitParticles) particles.update(delta) else particles.clear()
        updateTarget(target, now, delta, partialTicks)
        updateProjection(target, partialTicks)

        val active = entity != null && (lostAt != 0L || (target != null && hasProj))
        visAnim.to(
            if (active) 1f else 0f,
            if (active) 180f else 200f,
            if (active) Ease.EMPHASIZED else Ease.EMPHASIZED_ACCELERATE
        )
        visAnim.update(delta)
        val fade = visAnim.value()
        if (fade <= 0.002f) {
            particles.clear()
            clearContent()
            return false
        }

        val targetWidth = cardWidth()
        widthAnim.to(targetWidth, 200f, Ease.EMPHASIZED_DECELERATE)
        widthAnim.update(delta)
        val layoutWidth = widthAnim.value()
        val cardW = layoutWidth * scale
        val cardH = HEIGHT * scale

        updateCardPosition(sr, now, delta, cardW, cardH)
        hud.setDynamicBounds(cardX, cardY, cardW, cardH)

        val space = HudSpace(sr)
        drawSpace = space
        var bgDrawn = false
        if (isHudBlurOn() && hud.frosted && fade > 0.995f && BlurEngine.isAvailable()) {
            bgDrawn = BlurEngine.panel(cardX, cardY, cardW, cardH)
                .round(RADIUS * scale)
                .smooth()
                .tint(withAlpha(SURFACE_CONTAINER_HIGH, BLUR_COVERAGE))
                .draw()
        }

        canvas.begin(sr)
        try {
            // Root card: screen logical coordinates.
            drawScale = 1f
            drawOriginX = 0f
            drawOriginY = 0f
            if (!bgDrawn) {
                drawRoundedRect(
                    cardX, cardY, cardW, cardH, RADIUS * scale,
                    scaleAlpha(withAlpha(SURFACE_CONTAINER_HIGH, 0.93f), fade)
                )
            }
            if (fade > 0.002f) {
                val lowFactor = lowHealthAnim.value().coerceIn(0f, 1f)
                val pulse = 0.55f + 0.45f * (0.5f + 0.5f * sin((now % 1600L) / 1600.0 * Math.PI * 2.0).toFloat())
                val borderEmphasis = max(hitVisual.coerceIn(0f, 1f), lowFactor * pulse).coerceIn(0f, 1f)
                val borderColor = scaleAlpha(
                    mixSrgb(Color.WHITE, HIT_RED, borderEmphasis),
                    (0.10f + 0.26f * borderEmphasis) * fade
                )
                drawRoundedOutline(cardX, cardY, cardW, cardH, RADIUS * scale, max(1f, scale), borderColor)

                val centerX = cardX + cardW / 2f
                val centerY = cardY + cardH / 2f
                val contentAlpha = fade * contentAnim.value()
                val s = scale * (0.96f + 0.04f * fade)
                drawScale = s
                drawOriginX = centerX - (layoutWidth / 2f) * s
                drawOriginY = centerY - (HEIGHT / 2f) * s
                drawCard(layoutWidth, contentAlpha)
            }
            canvas.flush()
        } finally {
            canvas.end()
            drawSpace = null
        }
        return true
    }

    private fun resolveTarget(): EntityLivingBase? {
        val player = MinecraftWrapper.player ?: return null
        val inEditor = mc.currentScreen is HudEditorScreen
        val killAura = Oxygen.moduleManager.getModule("KillAura")
        if (killAura != null && !killAura.toggle) {
            return if (inEditor) player else null
        }
        val target = KillAura.target
        if (target == null) {
            return if (inEditor) player else null
        }
        if (target === player || target.isDead || target.worldObj !== mc.theWorld) {
            return if (inEditor) player else null
        }
        return target
    }

    private fun updateTarget(
        target: EntityLivingBase?,
        now: Long,
        delta: Float,
        partialTicks: Float
    ) {
        if (target != null) {
            if (target !== entity) {
                val switching = entity != null
                entity = target
                switchedAt = now
                contentAnim.set(if (switching) 0.2f else 0.55f)
                contentAnim.to(1f, if (switching) 180f else 220f, Ease.DECELERATE)
                healthFillAnim.set(healthRatio(target))
                healthLagAnim.set(healthRatio(target))
                resetHit()
                if (!switching) {
                    cardPlaced = false
                }
            }
            lostAt = 0L
            refresh(target)
            trackHit(target, partialTicks)
        } else if (entity != null) {
            hitPulse = 0f
            if (lostAt == 0L) {
                lostAt = now
            }
            if (now - lostAt >= (hud.linger.toFloat() * 1000f).toLong()) {
                entity = null
            }
        }
        val blend = 1f - exp(-delta / 38f)
        hitVisual += (hitPulse - hitVisual) * blend
        if (hitVisual < 0.002f) {
            hitVisual = 0f
        }
        contentAnim.update(delta)
        healthFillAnim.update(delta)
        healthLagAnim.update(delta)
        lowHealthAnim.to(if (healthRatio() <= 0.3f) 1f else 0f, 250f, Ease.DECELERATE)
        lowHealthAnim.update(delta)
    }

    private fun refresh(target: EntityLivingBase) {
        cachedName = target.displayName.unformattedText
        health = target.health
        maxHealth = max(target.maxHealth, 1f)
        absorption = max(target.absorptionAmount, 0f)
        val clientPlayer = target as? AbstractClientPlayer
        isPlayerTarget = clientPlayer != null
        cachedSkin = clientPlayer?.locationSkin
        healthFillAnim.to(healthRatio(), 250f, Ease.DECELERATE)
        healthLagAnim.to(healthRatio(), 650f, Ease.DECELERATE)
    }

    private fun trackHit(target: EntityLivingBase, partialTicks: Float) {
        val hurtTime = target.hurtTime
        val hurt = ((hurtTime - partialTicks) / 10f).coerceIn(0f, 1f)
        hitPulse = if (hud.hitAnimation) hurt else 0f

        val freshHit = hurtTime > lastHurtTime
        lastHurtTime = hurtTime
        if (!hud.hitParticles || !freshHit) {
            return
        }
        val accent = PRIMARY.rgb
        val accentAlt = TERTIARY.rgb
        val wanted = BURST_PER_HIT * hud.particleAmount.toFloat()
        var count = wanted.toInt()
        if (random.nextFloat() < wanted - count) {
            count++
        }
        particles.burst(AVATAR_CENTER, AVATAR_CENTER, count, hud.burstForce.toFloat(), accent, accentAlt)
    }

    private fun resetHit() {
        hitPulse = 0f
        hitVisual = 0f
        lastHurtTime = 0
        particles.clear()
    }

    private fun healthRatio(target: EntityLivingBase): Float =
        (target.health / max(target.maxHealth, 1f)).coerceIn(0f, 1f)

    private fun healthRatio(): Float = (health / max(maxHealth, 1f)).coerceIn(0f, 1f)

    private fun healthValueText(): String = String.format(Locale.ROOT, "%.1f", health)

    private fun healthTextWidth(): Float {
        if (!hud.showHealth) return 0f
        val valueWidth = Oxygen.fontmanager.font(FONT_HP).getStringWidth(healthValueText()).toFloat()
        val suffixWidth = Oxygen.fontmanager.font(FONT_HP_SUFFIX).getStringWidth("HP").toFloat()
        return valueWidth + HP_SUFFIX_GAP + suffixWidth
    }

    private fun contentWidth(): Float {
        val nameWidth = Oxygen.fontmanager.font(FONT_NAME).getStringWidth(cachedName).toFloat()
        return max(nameWidth, healthTextWidth()).coerceIn(CONTENT_MIN, CONTENT_MAX)
    }

    private fun cardWidth(): Float = PAD_L + AVATAR + GAP + contentWidth() + PAD_R

    private fun updateCardPosition(
        sr: ScaledResolution,
        now: Long,
        delta: Float,
        cardW: Float,
        cardH: Float
    ) {
        val screenW = sr.scaledWidth.toFloat()
        val screenH = sr.scaledHeight.toFloat()
        val uiScale = cardH / HEIGHT
        val edge = EDGE * uiScale
        val follow = entity != null && lostAt == 0L && hasProj
        val leftSide = hud.side.equals("Left", ignoreCase = true)

        var desiredX = cardX
        var desiredY = cardY
        if (follow) {
            val offset = projHalfWidth + BODY_GAP * uiScale
            val rawX = if (leftSide) projX - offset - cardW else projX + offset
            desiredX = rawX.coerceIn(edge, max(edge, screenW - cardW - edge))
            desiredY = (projY - cardH / 2f).coerceIn(edge, max(edge, screenH - cardH - edge))
        }

        val lingering = lostAt != 0L
        val switching = now - switchedAt < SWITCH_HOLD_MS
        val hidden = entity == null

        if (!cardPlaced) {
            if (follow) {
                cardX = desiredX
                cardY = desiredY
            }
            cardPlaced = true
        } else if (hidden || lingering || switching || !follow) {
        } else {
            val blend = 1f - exp(-delta / 70f)
            cardX += (desiredX - cardX) * blend
            cardY += (desiredY - cardY) * blend
        }
    }

    private fun drawCard(layoutWidth: Float, alpha: Float) {
        drawAvatar(alpha)

        val contentX = CONTENT_X
        val contentW = max(1f, layoutWidth - contentX - PAD_R)
        val low = lowHealthAnim.value().coerceIn(0f, 1f)
        val nameFont = Oxygen.fontmanager.font(FONT_NAME)
        val nameH = nameFont.getHeight().toFloat()
        val hpFont = Oxygen.fontmanager.font(FONT_HP)
        val hpH = hpFont.getHeight().toFloat()
        val hpVisible = hud.showHealth
        val hpBlock = if (hpVisible) HP_GAP + hpH else 0f
        val blockH = nameH + hpBlock + BAR_GAP + BAR_H
        val top = (HEIGHT - blockH) / 2f
        val nameCenterY = top + nameH / 2f
        val hpCenterY = top + nameH + HP_GAP + hpH / 2f
        val barY = top + nameH + hpBlock + BAR_GAP

        val label = truncateText(FONT_NAME, cachedName, contentW)
        drawText(FONT_NAME, label, contentX, nameCenterY, scaleAlpha(ON_SURFACE, alpha), ALIGN_LEFT)

        if (hpVisible) {
            val hpText = healthValueText()
            val valueWidth = hpFont.getStringWidth(hpText).toFloat()
            val suffixFont = Oxygen.fontmanager.font(FONT_HP_SUFFIX)
            val suffixCenterY = hpCenterY + (hpFont.getHeight() - suffixFont.getHeight()) / 2f
            drawText(FONT_HP, hpText, contentX, hpCenterY, scaleAlpha(mixSrgb(PRIMARY, ERROR, low), alpha), ALIGN_LEFT)
            drawText(
                FONT_HP_SUFFIX, "HP", contentX + valueWidth + HP_SUFFIX_GAP, suffixCenterY,
                scaleAlpha(mixSrgb(HP_SUFFIX, ERROR, low), alpha), ALIGN_LEFT
            )
        }

        drawHealthBar(contentX, barY, contentW, alpha)
        particles.render(
            alpha,
            { cx, cy, radius, color -> canvas.circle(localVx(cx), localVy(cy), localLen(radius), color) },
            { cx, cy, radius, color, a -> drawGlow(cx, cy, radius, color, a) }
        )
    }

    private fun drawAvatar(alpha: Float) {
        if (!isPlayerTarget) {
            return
        }
        val hit = hitVisual.coerceIn(0f, 1f)
        val squash = 1f - HIT_SHRINK * hit
        fun ax(v: Float) = AVATAR_CENTER + (v - AVATAR_CENTER) * squash
        fun asz(v: Float) = v * squash

        drawRoundedRect(
            ax(PAD_L), ax(AVATAR_Y), asz(AVATAR), asz(AVATAR), AVATAR_RADIUS * squash,
            scaleAlpha(SECONDARY_CONTAINER, alpha)
        )
        val skin = cachedSkin
        if (skin != null) {
            val tint = if (hit > 0.01f) {
                Color(mixSrgb(Color.WHITE, HIT_RED, hit * 0.85f), true)
            } else {
                Color.WHITE
            }
            drawTextureSubrect(
                skin, ax(PAD_L + 2f), ax(AVATAR_Y + 2f), asz(AVATAR - 4f), asz(AVATAR - 4f),
                8f / 64f, 8f / 64f, 16f / 64f, 16f / 64f,
                scaleAlpha(tint, alpha)
            )
        } else {
            val letter = if (cachedName.isEmpty()) "?" else cachedName.substring(0, 1).uppercase(Locale.ROOT)
            val base = if (hit > 0.01f) {
                Color(mixSrgb(ON_SECONDARY_CONTAINER, HIT_RED, hit * 0.85f), true)
            } else {
                ON_SECONDARY_CONTAINER
            }
            drawText(FONT_NAME, letter, AVATAR_CENTER, AVATAR_CENTER, scaleAlpha(base, alpha), ALIGN_CENTER)
        }
        if (hit > 0.01f) {
            drawGlow(AVATAR_CENTER, AVATAR_CENTER, AVATAR * 0.5f * squash, ERROR.rgb, 0.20f * hit * alpha)
        }
    }

    private fun drawHealthBar(barX: Float, barY: Float, barWidth: Float, alpha: Float) {
        val fill = healthFillAnim.value().coerceIn(0f, 1f)
        val lag = healthLagAnim.value().coerceIn(0f, 1f)
        val low = lowHealthAnim.value().coerceIn(0f, 1f)
        val fillColor = mixSrgb(PRIMARY, ERROR, low)
        val track = mixLinear(SURFACE_CONTAINER_HIGH, SURFACE_CONTAINER_HIGHEST, 0.9f)

        drawRoundedRect(barX, barY, barWidth, BAR_H, BAR_H / 2f, scaleAlpha(track, alpha))

        if (lag > fill + 0.002f) {
            drawRoundedRect(
                barX, barY, barWidth * lag, BAR_H, BAR_H / 2f,
                scaleAlpha(withAlpha(ERROR, 0.55f), alpha)
            )
        }
        if (fill > 0.002f) {
            drawRoundedRect(
                barX, barY, barWidth * fill, BAR_H, BAR_H / 2f,
                scaleAlpha(fillColor, alpha)
            )
        }
        val absorb = (absorption / maxHealth).coerceIn(0f, 1f - fill)
        if (absorb > 0.002f) {
            drawRoundedRect(
                barX + barWidth * fill, barY, barWidth * absorb, BAR_H, BAR_H / 2f,
                scaleAlpha(TERTIARY, alpha)
            )
        }
    }

    private fun drawText(size: Int, text: String, x: Float, yCenter: Float, color: Int, align: Int) {
        if (text.isEmpty() || ((color ushr 24) and 0xFF) <= 0) {
            return
        }
        val space = drawSpace ?: return
        val w = Oxygen.fontmanager.font(size).getStringWidth(text).toFloat()
        val tx = when (align) {
            ALIGN_CENTER -> x - w / 2f
            ALIGN_RIGHT -> x - w
            else -> x
        }
        canvas.text(
            space.vx(drawOriginX + tx * drawScale),
            space.vy(drawOriginY + yCenter * drawScale),
            text,
            space.baseSize(size * drawScale),
            color
        )
    }

    private fun truncateText(size: Int, text: String, maxWidth: Float): String {
        if (text.isEmpty()) {
            return text
        }
        val font = Oxygen.fontmanager.font(size)
        if (font.getStringWidth(text) <= maxWidth + 0.05f) {
            return text
        }
        val ellipsis = "..."
        val budget = maxWidth - font.getStringWidth(ellipsis)
        var low = 0
        var high = text.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (font.getStringWidth(text.substring(0, mid)) <= budget) {
                low = mid
            } else {
                high = mid - 1
            }
        }
        return text.substring(0, low) + ellipsis
    }

    private fun localVx(x: Float): Float {
        val space = drawSpace ?: return 0f
        return space.vx(drawOriginX + x * drawScale)
    }

    private fun localVy(y: Float): Float {
        val space = drawSpace ?: return 0f
        return space.vy(drawOriginY + y * drawScale)
    }

    private fun localLen(v: Float): Float {
        val space = drawSpace ?: return 0f
        return v * drawScale / space.scale
    }

    private fun drawRoundedRect(x: Float, y: Float, w: Float, h: Float, radius: Float, color: Int) {
        if (w <= 0f || h <= 0f || ((color ushr 24) and 0xFF) <= 0) return
        val r = min(radius, min(w, h) / 2f).coerceAtLeast(0f)
        canvas.roundRect(localVx(x), localVy(y), localLen(w), localLen(h), localLen(r), color)
    }

    private fun drawRoundedOutline(
        x: Float, y: Float, w: Float, h: Float, radius: Float, thickness: Float, color: Int
    ) {
        if (w <= 0f || h <= 0f || thickness <= 0f || ((color ushr 24) and 0xFF) <= 0) return
        val r = min(radius, min(w, h) / 2f).coerceAtLeast(0f)
        canvas.outline(localVx(x), localVy(y), localLen(w), localLen(h), localLen(r), color, localLen(thickness))
    }

    private fun drawTextureSubrect(
        texture: ResourceLocation,
        x: Float, y: Float, w: Float, h: Float,
        u0: Float, v0: Float, u1: Float, v1: Float,
        color: Int
    ) {
        if (w <= 0f || h <= 0f || ((color ushr 24) and 0xFF) <= 0) return
        val textureId = try {
            mc.textureManager.bindTexture(texture)
            mc.textureManager.getTexture(texture)?.glTextureId ?: 0
        } catch (_: Throwable) {
            0
        }
        if (textureId == 0) return
        canvas.texture(localVx(x), localVy(y), localLen(w), localLen(h), 0f, u0, v0, u1, v1, textureId, color)
    }

    private fun drawGlow(cx: Float, cy: Float, radius: Float, color: Int, alpha: Float) {
        if (radius <= 0f || alpha <= 0f) return
        val rgb = color and 0xFFFFFF
        fun layer(r: Float, a: Float) {
            if (r <= 0f || a <= 0f) return
            val aByte = (a.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            canvas.circle(localVx(cx), localVy(cy), localLen(r), rgb or (aByte shl 24))
        }
        layer(radius, alpha * 0.10f)
        layer(radius * 0.72f, alpha * 0.16f)
        layer(radius * 0.45f, alpha * 0.28f)
        layer(radius * 0.22f, alpha * 0.50f)
    }

    private fun clearContent() {
        if (entity == null && visAnim.isDone() && visAnim.value() <= 0.002f) {
            cachedName = ""
            health = 0f
            absorption = 0f
            cachedSkin = null
            isPlayerTarget = false
            cardPlaced = false
        }
    }

    private fun tick(): Float {
        val now = System.nanoTime()
        val delta = if (lastFrameNanos == 0L) 16f else min((now - lastFrameNanos) / 1_000_000f, 100f)
        lastFrameNanos = now
        return delta
    }

    private fun withAlpha(color: Color, alpha: Float): Int {
        val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
        return (color.rgb and 0xFFFFFF) or (a shl 24)
    }

    private fun scaleAlpha(color: Color, factor: Float): Int {
        val a = (color.alpha * factor.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (color.rgb and 0xFFFFFF) or (a shl 24)
    }

    private fun scaleAlpha(color: Int, factor: Float): Int {
        val a = ((((color ushr 24) and 0xFF) * factor.coerceIn(0f, 1f))).roundToInt().coerceIn(0, 255)
        return (color and 0xFFFFFF) or (a shl 24)
    }

    private fun mixSrgb(from: Color, to: Color, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        val fr = from.rgb
        val tr = to.rgb
        val r = (((fr shr 16) and 0xFF) + (((tr shr 16) and 0xFF) - ((fr shr 16) and 0xFF)) * k).roundToInt()
        val g = (((fr shr 8) and 0xFF) + (((tr shr 8) and 0xFF) - ((fr shr 8) and 0xFF)) * k).roundToInt()
        val b = ((fr and 0xFF) + ((tr and 0xFF) - (fr and 0xFF)) * k).roundToInt()
        return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
    }

    private fun mixLinear(from: Color, to: Color, t: Float): Int {
        val k = t.coerceIn(0f, 1f).toDouble()
        val fr = from.rgb
        val tr = to.rgb
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.040449936) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4)
        }
        fun srgb(v: Double): Int {
            val x = if (v <= 0.0031308) v * 12.92 else 1.055 * Math.pow(v, 1.0 / 2.4) - 0.055
            return Math.round(x * 255.0).toInt().coerceIn(0, 255)
        }
        val r = srgb(lin((fr shr 16) and 0xFF) + (lin((tr shr 16) and 0xFF) - lin((fr shr 16) and 0xFF)) * k)
        val g = srgb(lin((fr shr 8) and 0xFF) + (lin((tr shr 8) and 0xFF) - lin((fr shr 8) and 0xFF)) * k)
        val b = srgb(lin(fr and 0xFF) + (lin(tr and 0xFF) - lin(fr and 0xFF)) * k)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}

private class Anim(initial: Float) {
    private var current = initial
    private var target = initial
    private var start = initial
    private var duration = 0f
    private var elapsed = 0f
    private var ease: Ease = Ease.DECELERATE

    fun to(newTarget: Float, durationMs: Float, easing: Ease) {
        if (newTarget == target) {
            return
        }
        start = value()
        target = newTarget
        duration = durationMs.coerceAtLeast(0f)
        ease = easing
        elapsed = 0f
    }

    fun set(v: Float) {
        current = v
        target = v
        duration = 0f
        elapsed = 0f
    }

    fun update(deltaMs: Float) {
        if (!isDone()) {
            elapsed = min(elapsed + deltaMs, duration)
        }
    }

    fun isDone(): Boolean = duration <= 0f || elapsed >= duration

    fun value(): Float =
        if (duration <= 0f) target else start + (target - start) * ease.get(elapsed / duration)
}

private class Ease(
    private val x1: Double,
    private val y1: Double,
    private val x2: Double,
    private val y2: Double
) {
    fun get(t: Float): Float {
        if (t <= 0f) return 0f
        if (t >= 1f) return 1f
        return bezierY(solveX(t.toDouble())).toFloat()
    }

    private fun solveX(x: Double): Double {
        var current = x
        for (i in 0..7) {
            val error = bezierX(current) - x
            if (Math.abs(error) < 1.0E-6) return current
            val derivative = bezierDX(current)
            if (Math.abs(derivative) < 1.0E-6) break
            current -= error / derivative
        }
        var lo = 0.0
        var hi = 1.0
        current = x
        while (lo < hi) {
            val error = bezierX(current) - x
            if (Math.abs(error) < 1.0E-6) return current
            if (error < 0.0) lo = current else hi = current
            val next = (lo + hi) / 2.0
            if (Math.abs(next - current) < 1.0E-9) return current
            current = next
        }
        return current
    }

    private fun bezierX(t: Double): Double {
        val inv = 1.0 - t
        return 3.0 * inv * inv * t * x1 + 3.0 * inv * t * t * x2 + t * t * t
    }

    private fun bezierY(t: Double): Double {
        val inv = 1.0 - t
        return 3.0 * inv * inv * t * y1 + 3.0 * inv * t * t * y2 + t * t * t
    }

    private fun bezierDX(t: Double): Double {
        val inv = 1.0 - t
        return 3.0 * inv * inv * x1 + 6.0 * inv * t * (x2 - x1) + 3.0 * t * t * (1.0 - x2)
    }

    companion object {
        val EMPHASIZED_DECELERATE = Ease(0.2, 0.0, 0.0, 1.0)
        val DECELERATE = Ease(0.0, 0.0, 0.0, 1.0)
        val EMPHASIZED = Ease(0.05, 0.7, 0.1, 1.0)
        val EMPHASIZED_ACCELERATE = Ease(0.3, 0.0, 1.0, 1.0)
    }
}

private class TargetHudParticles {

    private class Particle {
        var x = 0f
        var y = 0f
        var vxFast = 0f
        var vyFast = 0f
        var vxSlow = 0f
        var vySlow = 0f
        var size = 0f
        var alpha = 0f
        var age = 0f
        var color = 0
    }

    private val particles = ArrayList<Particle>()
    private val random = Random()

    fun burst(x: Float, y: Float, count: Int, force: Float, accent: Int, accentAlt: Int) {
        var i = 0
        while (i < count && particles.size < MAX) {
            val p = Particle()
            p.x = x
            p.y = y
            val angle = random.nextFloat() * (Math.PI * 2.0).toFloat()
            val speed = (SPEED_MIN + random.nextFloat() * (SPEED_MAX - SPEED_MIN)) * force
            val cs = cos(angle.toDouble()).toFloat() * speed
            val sn = sin(angle.toDouble()).toFloat() * speed
            p.vxFast = cs * FAST_SHARE
            p.vyFast = sn * FAST_SHARE
            p.vxSlow = cs * SLOW_SHARE
            p.vySlow = sn * SLOW_SHARE
            p.size = 2.0f + random.nextFloat() * 2.4f
            p.color = mixSrgbLocal(accent, accentAlt, random.nextFloat())
            p.alpha = 40f + random.nextFloat() * 215f
            particles.add(p)
            i++
        }
    }

    fun update(deltaMs: Float) {
        if (particles.isEmpty()) {
            return
        }
        val ms = deltaMs.coerceIn(0f, 100f)
        val fastDecay = exp(-ms / FAST_TAU)
        val slowDecay = exp(-ms / SLOW_TAU)
        val fastTravel = FAST_TAU * (1f - fastDecay)
        val slowTravel = SLOW_TAU * (1f - slowDecay)
        val iterator = particles.iterator()
        while (iterator.hasNext()) {
            val p = iterator.next()
            p.x += p.vxFast * fastTravel + p.vxSlow * slowTravel
            p.y += p.vyFast * fastTravel + p.vySlow * slowTravel
            p.vxFast *= fastDecay
            p.vyFast *= fastDecay
            p.vxSlow *= slowDecay
            p.vySlow *= slowDecay
            p.alpha -= ms * FADE_PER_MS
            p.age += ms
            if (p.alpha <= 0f || p.age >= MAX_AGE) {
                iterator.remove()
            }
        }
    }

    fun render(
        alphaScale: Float,
        drawCircle: (Float, Float, Float, Int) -> Unit,
        drawGlow: (Float, Float, Float, Int, Float) -> Unit
    ) {
        if (particles.isEmpty() || alphaScale <= 0f) return
        for (p in particles) {
            val alpha = (p.alpha / 255f).coerceIn(0f, 1f)
            if (alpha <= 0f) continue
            drawCircle(
                p.x + p.size / 2f, p.y + p.size / 2f, p.size / 2f,
                withAlphaLocal(p.color, alpha * alphaScale)
            )
        }
        for (p in particles) {
            val alpha = (p.alpha / 255f).coerceIn(0f, 1f) * alphaScale
            if (alpha > 0f) {
                drawGlow(
                    p.x + p.size / 2f, p.y + p.size / 2f,
                    p.size * GLOW_SCALE + GLOW_PAD, p.color, alpha * GLOW_STRENGTH
                )
            }
        }
    }

    fun clear() {
        particles.clear()
    }

    companion object {
        private const val MAX_AGE = 3000f
        private const val FADE_PER_MS = 1f / 18f
        private const val MAX = 260
        private const val SPEED_MIN = 0.18f
        private const val SPEED_MAX = 0.40f
        private const val FAST_SHARE = 0.86f
        private const val SLOW_SHARE = 0.14f
        private const val FAST_TAU = 95f
        private const val SLOW_TAU = 780f
        private const val GLOW_SCALE = 1.15f
        private const val GLOW_PAD = 2.2f
        private const val GLOW_STRENGTH = 0.40f
        private const val SEGMENTS = 14

        private fun withAlphaLocal(color: Int, alpha: Float): Int {
            val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
            return (color and 0xFFFFFF) or (a shl 24)
        }

        private fun mixSrgbLocal(from: Int, to: Int, t: Float): Int {
            val k = t.coerceIn(0f, 1f)
            val r = (((from shr 16) and 0xFF) + (((to shr 16) and 0xFF) - ((from shr 16) and 0xFF)) * k).roundToInt()
            val g = (((from shr 8) and 0xFF) + (((to shr 8) and 0xFF) - ((from shr 8) and 0xFF)) * k).roundToInt()
            val b = ((from and 0xFF) + ((to and 0xFF) - (from and 0xFF)) * k).roundToInt()
            return (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        }
    }
}
