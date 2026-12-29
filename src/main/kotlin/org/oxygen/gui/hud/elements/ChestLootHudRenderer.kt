package org.oxygen.gui.hud.elements

import net.minecraft.block.Block
import net.minecraft.block.BlockChest
import net.minecraft.block.BlockEnderChest
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.init.Blocks
import net.minecraft.init.Items
import net.minecraft.inventory.ContainerChest
import net.minecraft.item.ItemStack
import net.minecraft.tileentity.TileEntityChest
import net.minecraft.tileentity.TileEntityEnderChest
import net.minecraft.util.BlockPos
import net.minecraft.util.EnumFacing
import net.minecraft.util.MovingObjectPosition
import org.oxygen.Oxygen
import org.oxygen.graphics.effects.BlurEngine
import org.oxygen.graphics.render2d.Canvas2D
import org.oxygen.graphics.render2d.IconBridge
import org.oxygen.graphics.render3d.WorldToScreen
import org.oxygen.gui.hud.HudSpace
import org.oxygen.managers.HudManager
import org.oxygen.module.modules.player.ChestAura
import org.oxygen.module.modules.player.ChestStealer
import org.oxygen.utils.ChestStealerUtils
import org.oxygen.utils.Lang
import org.oxygen.utils.MinecraftWrapper
import java.awt.Color
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the floating ChestLoot card.
 *
 * Layout follows the Oxygen HUD language shared with TargetHUD / TabGui: `#252229` frosted card
 * (13 radius), 1px white 10% border, flat white primary text, `#B7B1C2` muted captions and a single
 * white accent bar. Content mirrors NeoRaven's chest sheet: header (chest icon, title, taken/total
 * pill), 9x3 slot grid with next-slot highlight and taken-item ripples, footer status + progress.
 */
class ChestLootHudRenderer(private val hud: ChestLootHudElement) {

    companion object {
        private const val PAD = 12f
        private const val HEADER_CY = 19f
        private const val TITLE_X = 34f
        private const val HEADER_ICON = 16f
        private const val FONT_TITLE = 13
        private const val FONT_BADGE = 10
        private const val FONT_CAPTION = 9
        private const val FONT_COUNT = 7
        private const val BADGE_H = 16f

        private const val GRID_Y = 36f
        private const val CELL = 22f
        private const val CELL_GAP = 3f
        private const val PITCH = CELL + CELL_GAP
        private const val GRID_H = 3f * CELL + 2f * CELL_GAP
        private const val CELL_RADIUS = 6f
        private const val NEXT_CELL_RADIUS = 7.5f

        private const val FOOTER_GAP = 8f
        private const val CAPTION_H = 10f
        private const val BAR_GAP = 5f
        private const val BAR_H = 4f
        private const val PAD_BOTTOM = 10f

        private const val CARD_W = PAD * 2f + 9f * CELL + 8f * CELL_GAP
        private const val CARD_H = GRID_Y + GRID_H + FOOTER_GAP + CAPTION_H + BAR_GAP + BAR_H + PAD_BOTTOM
        private const val RADIUS = 13f
        private const val ANCHOR_GAP = 8f
        private const val EDGE = 8f

        private const val SLOT_COUNT = 27
        private const val RIPPLE_MS = 220f
        private const val GHOST_MS = 180f

        private const val BLUR_COVERAGE = 0.68f
        private const val SOLID_ALPHA = 0.93f

        private const val ALIGN_LEFT = 0
        private const val ALIGN_CENTER = 1
        private const val ALIGN_RIGHT = 2

        private val SURFACE_HIGH = Color(0x25, 0x22, 0x29)
        private val SURFACE_CELL = Color(0x2E, 0x2B, 0x32)
        private val TEXT_TITLE = Color(0xEC, 0xEC, 0xF1)
        private val TEXT_PRIMARY = Color(0xFF, 0xFF, 0xFF)
        private val TEXT_MUTED = Color(0xB7, 0xB1, 0xC2)
        private val TRACK = Color(0x30, 0x2C, 0x36)

        private val HEADER_ICON_STACK = ItemStack(Blocks.chest)
    }

    private val mc: Minecraft get() = Minecraft.getMinecraft()

    private val canvas = Canvas2D()
    private var drawSpace: HudSpace? = null
    private var drawScale = 1f
    private var drawOriginX = 0f
    private var drawOriginY = 0f

    private var session: LootSession? = null
    private var preview: LootSession? = null

    private var visAnim = 0f
    private var progressAnim = 0f
    private var cardX = 0f
    private var cardY = 0f
    private var cardPlaced = false
    private var lastFrameNanos = 0L

    private val projOut = FloatArray(3)
    private var projX = 0f
    private var projY = 0f

    // ---- entry points ----

    fun render(sr: ScaledResolution): Boolean {
        if (!MinecraftWrapper.isInGame) {
            return false
        }
        val nowNs = System.nanoTime()
        val delta = if (lastFrameNanos == 0L) 16f else min((nowNs - lastFrameNanos) / 1_000_000f, 100f)
        lastFrameNanos = nowNs
        val now = System.currentTimeMillis()

        val active = activeContainer()
        syncSession(active, now)
        val s = session ?: return false
        val live = active != null && s.container === active && !s.finished
        if (live) {
            updateLive(s, now)
        }

        val lingerMs = (hud.linger.toFloat().coerceIn(0f, 2f) * 1000f).toLong()
        if (!live && s.finished && now - s.endedAt > lingerMs + 220L) {
            clearSession()
            return false
        }

        if (live) {
            val projected = WorldToScreen.valid &&
                WorldToScreen.projectWorldInto(s.anchorX, s.anchorY, s.anchorZ, projOut)
            if (!projected) {
                // Chest left the view: keep tracking but hide until it re-enters the frustum.
                cardPlaced = false
                return false
            }
            projX = projOut[0]
            projY = projOut[1]
        } else if (!cardPlaced) {
            return false
        }

        val scale = hud.scale.toFloat().coerceIn(0.5f, 1.5f)
        val cardW = CARD_W * scale
        val cardH = CARD_H * scale
        val screenW = sr.scaledWidth.toFloat()
        val screenH = sr.scaledHeight.toFloat()
        val edge = EDGE * scale
        if (live) {
            val desiredX = (projX - cardW / 2f).coerceIn(edge, max(edge, screenW - cardW - edge))
            val desiredY = (projY - cardH - ANCHOR_GAP * scale).coerceIn(edge, max(edge, screenH - cardH - edge))
            if (!cardPlaced) {
                cardX = desiredX
                cardY = desiredY
                cardPlaced = true
            } else {
                val blend = 1f - exp(-delta / 70f)
                cardX += (desiredX - cardX) * blend
                cardY += (desiredY - cardY) * blend
            }
        }

        val wantVisible = live || now - s.endedAt <= lingerMs
        val target = if (wantVisible) 1f else 0f
        val k = 1f - exp(-delta / 70f)
        visAnim += (target - visAnim) * k
        if (visAnim > 0.998f) visAnim = 1f
        if (visAnim < 0.002f) visAnim = 0f
        if (visAnim <= 0.002f) {
            clearSession()
            return false
        }

        val targetProgress = if (s.total > 0) (s.taken.toFloat() / s.total).coerceIn(0f, 1f) else 0f
        val kp = 1f - exp(-delta / 90f)
        progressAnim += (targetProgress - progressAnim) * kp
        if (kotlin.math.abs(targetProgress - progressAnim) < 0.002f) {
            progressAnim = targetProgress
        }

        hud.setDynamicBounds(cardX, cardY, cardW, cardH)
        drawCard(sr, s, cardX, cardY, cardW, cardH, scale, visAnim, progressAnim, now)
        return true
    }

    fun renderPreview(sr: ScaledResolution): Boolean {
        val s = preview ?: buildPreview().also { preview = it }
        val scale = hud.scale.toFloat().coerceIn(0.5f, 1.5f)
        val cardW = CARD_W * scale
        val cardH = CARD_H * scale
        val cardX = (sr.scaledWidth - cardW) / 2f
        val cardY = (sr.scaledHeight - cardH) / 2f
        hud.setDynamicBounds(cardX, cardY, cardW, cardH)
        drawCard(sr, s, cardX, cardY, cardW, cardH, scale, 1f, 0.25f, System.currentTimeMillis())
        return true
    }

    // ---- session tracking ----

    private fun activeContainer(): ContainerChest? {
        val player = mc.thePlayer ?: return null
        val open = player.openContainer as? ContainerChest ?: return null
        val stealer = Oxygen.moduleManager.getModule("ChestStealer") as? ChestStealer
        if (stealer?.toggle == true) return open
        if (ChestAura.isLootingActive()) return open
        return null
    }

    private fun syncSession(active: ContainerChest?, now: Long) {
        val current = session
        if (active != null) {
            if (current != null && current.container !== active && !current.finished) {
                current.finished = true
                current.endedAt = now
            }
            if (current == null || current.container !== active) {
                val created = createSession(active)
                if (created != null) {
                    session = created
                    cardPlaced = false
                    visAnim = 0f
                    progressAnim = 0f
                }
            }
        } else if (current != null && !current.finished) {
            current.finished = true
            current.endedAt = now
        }
    }

    private fun createSession(container: ContainerChest): LootSession? {
        val lower = container.lowerChestInventory ?: return null
        val count = lower.sizeInventory
        if (count <= 0) return null
        val slots = arrayOfNulls<ItemStack>(count)
        var anyItem = false
        for (i in 0 until count) {
            val stack = lower.getStackInSlot(i) ?: continue
            slots[i] = stack.copy()
            anyItem = true
        }
        if (!anyItem) return null
        val planned = ChestStealerUtils.plannedSlots(container)
        if (planned.isEmpty()) return null
        val anchor = resolveChestAnchor() ?: return null
        val title = stripFormatting(lower.displayName?.unformattedText ?: Lang.tr("hud.chestloot.preview_title"))
        val s = LootSession(
            container, title, planned, slots,
            anchor[0], anchor[1], anchor[2]
        )
        s.startedAt = System.currentTimeMillis()
        return s
    }

    private fun updateLive(s: LootSession, now: Long) {
        val lower = s.container?.lowerChestInventory ?: return
        val count = min(lower.sizeInventory, s.slotCount)
        for (i in 0 until count) {
            val cur = lower.getStackInSlot(i)
            val prev = s.lastStacks[i]
            if (prev != null) {
                if (cur == null) {
                    recordTransfer(s, i, prev, prev.stackSize, now)
                } else if (cur.item !== prev.item || cur.itemDamage != prev.itemDamage) {
                    recordTransfer(s, i, prev, prev.stackSize, now)
                } else if (cur.stackSize < prev.stackSize) {
                    recordTransfer(s, i, prev, prev.stackSize - cur.stackSize, now)
                }
            }
            val copy = cur?.copy()
            s.lastStacks[i] = copy
            s.snapshot[i] = copy
        }
        s.transfers.removeAll { now - it.time > RIPPLE_MS.toLong() + 100L }
        if (!s.finished) {
            val remaining = s.planned.any { idx -> idx in 0 until count && s.snapshot[idx] != null }
            if (!remaining) {
                s.finished = true
                s.completed = true
                s.endedAt = now
            }
        }
    }

    private fun recordTransfer(s: LootSession, slot: Int, before: ItemStack, moved: Int, now: Long) {
        if (moved <= 0) return
        val ghost = before.copy()
        ghost.stackSize = moved
        s.transfers.add(LootTransfer(slot, ghost, now))
        s.taken++
    }

    private fun clearSession() {
        session = null
        visAnim = 0f
        progressAnim = 0f
        cardPlaced = false
    }

    // ---- chest anchor ----

    /**
     * Locates the chest block the player just opened. The client-side `ContainerChest` lower
     * inventory is a packet placeholder (`InventoryBasic`), so the TE identity cannot be matched;
     * prefer the crosshair hit and fall back to the closet chest/ender chest to the view ray.
     */
    private fun resolveChestAnchor(): DoubleArray? {
        val player = mc.thePlayer ?: return null
        val world = mc.theWorld ?: return null
        val hit = mc.objectMouseOver
        if (hit != null && hit.typeOfHit == MovingObjectPosition.MovingObjectType.BLOCK && hit.blockPos != null) {
            val block = world.getBlockState(hit.blockPos).block
            if (block is BlockChest || block is BlockEnderChest) {
                return anchorAt(world, hit.blockPos, block)
            }
        }
        val eyes = player.getPositionEyes(1f)
        val look = player.getLook(1f)
        var bestPos: BlockPos? = null
        var bestBlock: Block? = null
        var bestScore = Double.MAX_VALUE
        for (tile in world.loadedTileEntityList) {
            val pos = when (tile) {
                is TileEntityChest -> tile.pos
                is TileEntityEnderChest -> tile.pos
                else -> continue
            }
            val block = world.getBlockState(pos).block
            if (block !is BlockChest && block !is BlockEnderChest) continue
            val dx = pos.x + 0.5 - eyes.xCoord
            val dy = pos.y + 0.5 - eyes.yCoord
            val dz = pos.z + 0.5 - eyes.zCoord
            val distSq = dx * dx + dy * dy + dz * dz
            if (distSq > 9.0 * 9.0) continue
            val along = dx * look.xCoord + dy * look.yCoord + dz * look.zCoord
            val perpSq = if (along > 0.01) {
                val px = dx - look.xCoord * along
                val py = dy - look.yCoord * along
                val pz = dz - look.zCoord * along
                px * px + py * py + pz * pz
            } else {
                distSq + 100.0
            }
            val score = perpSq + distSq * 0.05
            if (score < bestScore) {
                bestScore = score
                bestPos = pos
                bestBlock = block
            }
        }
        return if (bestPos != null && bestBlock != null) anchorAt(world, bestPos, bestBlock) else null
    }

    /** Top center of the chest block; double chests anchor on the seam between their two halves. */
    private fun anchorAt(world: net.minecraft.world.World, pos: BlockPos, block: Block): DoubleArray {
        var x = pos.x.toDouble()
        var z = pos.z.toDouble()
        if (block is BlockChest) {
            for (face in EnumFacing.Plane.HORIZONTAL) {
                val np = pos.offset(face)
                if (world.getBlockState(np).block === block) {
                    x = (pos.x + np.x) * 0.5
                    z = (pos.z + np.z) * 0.5
                    break
                }
            }
        }
        return doubleArrayOf(x + 0.5, pos.y + 1.02, z + 0.5)
    }

    // ---- drawing ----

    private fun drawCard(
        sr: ScaledResolution,
        s: LootSession,
        cardX: Float,
        cardY: Float,
        cardW: Float,
        cardH: Float,
        scale: Float,
        fade: Float,
        progress: Float,
        now: Long
    ) {
        val space = HudSpace(sr)
        drawSpace = space
        var bgDrawn = false
        if (HudManager.blur && hud.frosted && fade > 0.995f && BlurEngine.isAvailable()) {
            bgDrawn = BlurEngine.panel(cardX, cardY, cardW, cardH)
                .round(RADIUS * scale)
                .tint(withAlpha(SURFACE_HIGH, BLUR_COVERAGE))
                .noGlow()
                .draw()
        }
        canvas.begin(sr)
        try {
            drawScale = 1f
            drawOriginX = 0f
            drawOriginY = 0f
            if (!bgDrawn) {
                drawRoundedRect(
                    cardX, cardY, cardW, cardH, RADIUS * scale,
                    scaleAlpha(withAlpha(SURFACE_HIGH, SOLID_ALPHA), fade)
                )
            }
            if (fade > 0.002f) {
                drawRoundedOutline(
                    cardX, cardY, cardW, cardH, RADIUS * scale, max(1f, scale),
                    scaleAlpha(withAlpha(Color.WHITE, 0.10f), fade)
                )
                val pop = 0.96f + 0.04f * fade
                val contentScale = scale * pop
                drawScale = contentScale
                drawOriginX = cardX + cardW / 2f - (CARD_W / 2f) * contentScale
                drawOriginY = cardY + cardH / 2f - (CARD_H / 2f) * contentScale
                drawContent(s, fade, progress, now)
            }
            canvas.flush()
        } finally {
            canvas.end()
            drawSpace = null
        }
    }

    private fun drawContent(s: LootSession, fade: Float, progress: Float, now: Long) {
        // Header
        IconBridge.drawItem(
            canvas, HEADER_ICON_STACK,
            localVx(PAD), localVy(HEADER_CY - HEADER_ICON / 2f),
            localLen(HEADER_ICON), localLen(HEADER_ICON),
            scaleAlpha(Color.WHITE, fade)
        )
        val badgeFont = Oxygen.fontmanager.font(FONT_BADGE)
        val badgeText = "${s.taken} / ${s.total}"
        val badgeW = max(44f, badgeFont.getStringWidth(badgeText) + 16f)
        val badgeX = CARD_W - PAD - badgeW
        val badgeY = HEADER_CY - BADGE_H / 2f
        drawRoundedRect(badgeX, badgeY, badgeW, BADGE_H, BADGE_H / 2f, scaleAlpha(withAlpha(Color.WHITE, 0.10f), fade))
        drawText(FONT_BADGE, badgeText, badgeX + badgeW / 2f, HEADER_CY + 0.5f, scaleAlpha(TEXT_PRIMARY, fade), ALIGN_CENTER)
        val titleMax = badgeX - 8f - TITLE_X
        val title = truncateText(FONT_TITLE, s.title, titleMax)
        drawText(FONT_TITLE, title, TITLE_X, HEADER_CY, scaleAlpha(TEXT_TITLE, fade), ALIGN_LEFT)

        // Slot grid
        val nextSlot = nextSlotOf(s)
        for (i in 0 until SLOT_COUNT) {
            val col = i % 9
            val row = i / 9
            val x = PAD + col * PITCH
            val y = GRID_Y + row * PITCH
            val next = i == nextSlot
            val radius = if (next) NEXT_CELL_RADIUS else CELL_RADIUS
            val fill = if (next) withAlpha(Color.WHITE, 0.14f) else withAlpha(SURFACE_CELL, 0.62f)
            drawRoundedRect(x, y, CELL, CELL, radius, scaleAlpha(fill, fade))
            if (next) {
                drawRoundedOutline(
                    x, y, CELL, CELL, radius, 1f,
                    scaleAlpha(withAlpha(Color.WHITE, 0.55f), fade)
                )
            }
            val stack = if (i < s.snapshot.size) s.snapshot[i] else null
            if (stack != null) {
                val icon = 16f
                val ix = x + (CELL - icon) / 2f
                val iy = y + (CELL - icon) / 2f
                IconBridge.drawItem(
                    canvas, stack, localVx(ix), localVy(iy),
                    localLen(icon), localLen(icon),
                    scaleAlpha(Color.WHITE, fade)
                )
                if (stack.stackSize > 1) {
                    drawText(
                        FONT_COUNT, stack.stackSize.toString(),
                        x + CELL - 2.5f, y + CELL - 5f,
                        scaleAlpha(TEXT_TITLE, fade), ALIGN_RIGHT, shadow = true
                    )
                }
            }
        }

        // Taken-item ripples + fading ghosts
        for (tr in s.transfers) {
            if (tr.slot !in 0..<SLOT_COUNT) continue
            val age = (now - tr.time).toFloat()
            if (age !in 0f..<RIPPLE_MS) continue
            val cx = PAD + (tr.slot % 9) * PITCH + CELL / 2f
            val cy = GRID_Y + (tr.slot / 9) * PITCH + CELL / 2f
            val t = (age / RIPPLE_MS).coerceIn(0f, 1f)
            val itemFade = (1f - age / GHOST_MS).coerceIn(0f, 1f)
            val slotEmpty = tr.slot >= s.snapshot.size || s.snapshot[tr.slot] == null
            if (slotEmpty && itemFade > 0.01f) {
                val icon = 16f
                IconBridge.drawItem(
                    canvas, tr.stack,
                    localVx(cx - icon / 2f), localVy(cy - icon / 2f),
                    localLen(icon), localLen(icon),
                    scaleAlpha(Color.WHITE, fade * itemFade)
                )
            }
            val opacity = (1f - t) * (1f - t)
            if (opacity > 0.01f) {
                val easeT = 1f - (1f - t) * (1f - t)
                val radius = 3f + (CELL / 2f - 4f) * easeT
                canvas.circle(
                    localVx(cx), localVy(cy), localLen(radius),
                    scaleAlpha(withAlpha(Color.WHITE, 0.12f * opacity), fade)
                )
                canvas.circleOutline(
                    localVx(cx), localVy(cy), localLen(radius),
                    scaleAlpha(withAlpha(Color.WHITE, 0.95f * opacity), fade),
                    localLen(1.4f - t * 0.6f)
                )
            }
        }

        // Footer
        val captionCy = GRID_Y + GRID_H + FOOTER_GAP + CAPTION_H / 2f
        val statusKey = if (s.completed) "hud.chestloot.finished" else "hud.chestloot.taking"
        drawText(FONT_CAPTION, Lang.tr(statusKey), PAD, captionCy, scaleAlpha(TEXT_MUTED, fade), ALIGN_LEFT)
        drawText(FONT_CAPTION, Lang.tr("hud.chestloot.brand"), CARD_W - PAD, captionCy, scaleAlpha(TEXT_MUTED, fade), ALIGN_RIGHT)

        // Progress bar
        val barX = PAD
        val barY = CARD_H - PAD_BOTTOM - BAR_H
        val barW = CARD_W - PAD * 2f
        drawRoundedRect(barX, barY, barW, BAR_H, BAR_H / 2f, scaleAlpha(TRACK, fade))
        val fill = progress.coerceIn(0f, 1f)
        if (fill > 0.002f) {
            drawRoundedRect(barX, barY, barW * fill, BAR_H, BAR_H / 2f, scaleAlpha(TEXT_PRIMARY, fade))
        }
    }

    private fun nextSlotOf(s: LootSession): Int {
        if (s.finished) return -1
        for (idx in s.planned) {
            if (idx in s.snapshot.indices && s.snapshot[idx] != null) return idx
        }
        return -1
    }

    private fun buildPreview(): LootSession {
        val slots = arrayOfNulls<ItemStack>(SLOT_COUNT)
        slots[2] = ItemStack(Items.diamond, 12)
        slots[3] = ItemStack(Items.iron_ingot, 64)
        slots[4] = ItemStack(Items.golden_apple, 3)
        slots[6] = ItemStack(Items.ender_pearl, 16)
        slots[11] = ItemStack(Items.diamond_sword)
        slots[12] = ItemStack(Items.bow)
        slots[14] = ItemStack(Items.arrow, 32)
        slots[20] = ItemStack(Items.cooked_beef, 24)
        val planned = listOf(0, 1, 2, 3, 4, 6, 11, 12)
        val s = LootSession(
            null, Lang.tr("hud.chestloot.preview_title"), planned, slots,
            0.0, 0.0, 0.0
        )
        s.taken = 2
        return s
    }

    // ---- helpers ----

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

    private fun drawText(
        size: Int, text: String, x: Float, yCenter: Float, color: Int, align: Int, shadow: Boolean = false
    ) {
        if (text.isEmpty() || ((color ushr 24) and 0xFF) <= 0) return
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
            color,
            shadow = shadow
        )
    }

    private fun truncateText(size: Int, text: String, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth <= 0f) return text
        val font = Oxygen.fontmanager.font(size)
        if (font.getStringWidth(text) <= maxWidth + 0.05f) return text
        val ellipsis = "..."
        val budget = maxWidth - font.getStringWidth(ellipsis)
        var low = 0
        var high = text.length
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (font.getStringWidth(text.substring(0, mid)) <= budget) low = mid else high = mid - 1
        }
        return text.substring(0, low) + ellipsis
    }

    private fun stripFormatting(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\u00a7' && i + 1 < text.length) {
                i += 2
                continue
            }
            sb.append(c)
            i++
        }
        return sb.toString()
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
}

private class LootSession(
    val container: ContainerChest?,
    val title: String,
    val planned: List<Int>,
    snapshot: Array<ItemStack?>,
    val anchorX: Double,
    val anchorY: Double,
    val anchorZ: Double
) {
    val slotCount: Int = snapshot.size
    val snapshot: Array<ItemStack?> = snapshot.copyOf()
    val lastStacks: Array<ItemStack?> = Array(snapshot.size) { snapshot[it]?.copy() }
    val transfers = ArrayList<LootTransfer>()
    val total: Int = planned.size
    var taken = 0
    var finished = false
    var completed = false
    var startedAt = 0L
    var endedAt = 0L
}

private class LootTransfer(val slot: Int, val stack: ItemStack, val time: Long)
