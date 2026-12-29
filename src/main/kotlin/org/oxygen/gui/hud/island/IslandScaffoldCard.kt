package org.oxygen.gui.hud.island

import net.minecraft.item.ItemStack
import org.oxygen.graphics.render2d.IconBridge
import org.oxygen.gui.hud.HudSpace
import org.oxygen.utils.MinecraftWrapper
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Epsilon Island scaffold-blocks card: block icon + animated progress ring with the remaining
 * hotbar block count in the centre. Moved from the old standalone ScaffoldBlocks HUD element.
 */
class IslandScaffoldCard : IslandCard(4) {

    private val progressAnim = IslandAnim(0f)
    private var active = false
    private var maxCount = 1
    private var spinDeg = 0f
    private var lastNanos = 0L
    private var stackRef: ItemStack? = null
    private var countRef: Int = 0

    override fun onDeactivated() {
        active = false
        lastNanos = 0L
    }

    fun prepare(space: HudSpace, deltaMs: Float, stack: ItemStack) {
        stackRef = stack
        val count = max(0, countBlocks(stack))
        countRef = count
        if (!active) {
            active = true
            maxCount = max(1, count)
            lastNanos = 0L
            progressAnim.set((count.toFloat() / maxCount).coerceIn(0f, 1f))
        }
        if (count > maxCount) maxCount = count
        val ratio = (count.toFloat() / max(1, maxCount)).coerceIn(0f, 1f)
        progressAnim.to(ratio, 180f, ::easeOutCubic)
        progressAnim.update(deltaMs)

        val now = System.nanoTime()
        val dt = if (lastNanos == 0L) 0f else ((now - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastNanos = now
        spinDeg = (spinDeg + SPIN_DEGREES_PER_SECOND * dt) % 360f

        targetWidth = PAD_L + ICON_SIZE + GAP + RING_SIZE + PAD_R
        targetHeight = PAD_Y * 2f + max(ICON_SIZE, RING_SIZE)
        targetRadius = targetHeight * 0.5f
    }

    override fun draw(draw: IslandDraw, width: Float, height: Float, alpha: Float) {
        val stack = stackRef ?: return
        val iconY = (height - ICON_SIZE) * 0.5f
        IconBridge.drawItem(
            draw.canvas, stack,
            draw.vx(PAD_L), draw.vy(iconY),
            draw.vs(ICON_SIZE), draw.vs(ICON_SIZE),
            islandAlpha(0xFFFFFFFF.toInt(), alpha)
        )

        val stroke = RING_STROKE
        val ringRadius = (RING_SIZE - stroke) * 0.5f
        val centerX = width - PAD_R - RING_SIZE * 0.5f
        val centerY = height * 0.5f

        draw.circleOutline(centerX, centerY, ringRadius, stroke, islandAlpha(IslandPalette.TRACK, alpha))

        val progress = progressAnim.value().coerceIn(0f, 1f)
        if (progress > 0.001f) {
            val steps = max(2, (progress * ARC_STEPS).roundToInt())
            val sweep = progress * 359f
            val phase = spinDeg / 360f
            for (i in 0 until steps) {
                val t = if (steps <= 1) 0f else i.toFloat() / (steps - 1)
                val angle = Math.toRadians((-90f + sweep * t).toDouble())
                val px = centerX + (cos(angle) * ringRadius).toFloat()
                val py = centerY + (sin(angle) * ringRadius).toFloat()
                draw.circle(px, py, stroke * 0.5f, islandAlpha(islandGradient(t + phase), alpha))
            }
        }

        val text = countRef.toString()
        val textH = draw.textHeight(COUNT_FONT)
        draw.text(
            COUNT_FONT, text, centerX, centerY - textH * 0.5f,
            islandAlpha(IslandPalette.TEXT_PRIMARY, alpha), centered = true
        )
    }

    private fun countBlocks(stack: ItemStack): Int {
        val player = MinecraftWrapper.player ?: return stack.stackSize
        val inventory = player.inventory ?: return stack.stackSize
        var total = 0
        for (i in 0..8) {
            val other = inventory.mainInventory.getOrNull(i) ?: continue
            if (other.item === stack.item && other.itemDamage == stack.itemDamage) {
                total += other.stackSize
            }
        }
        return if (total > 0) total else stack.stackSize
    }

    private companion object {
        private const val PAD_L = 10f
        private const val PAD_Y = 6f
        private const val PAD_R = 8f
        private const val ICON_SIZE = 26f
        private const val GAP = 8f
        private const val RING_SIZE = 30f
        private const val RING_STROKE = 2.6f
        /** Epsilon ScaffoldBlocksInstance.TEXT_SCALE = 8.5 em px. */
        private val COUNT_FONT = islandFont(8.5f)
        private const val ARC_STEPS = 64
        private const val SPIN_DEGREES_PER_SECOND = 240f
    }
}
