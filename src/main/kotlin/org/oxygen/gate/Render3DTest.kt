package org.oxygen.gate

import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiIngameMenu
import net.minecraft.client.gui.ScaledResolution
import net.minecraft.util.AxisAlignedBB
import net.minecraft.util.ScreenShotHelper
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import org.lwjgl.opengl.GL11
import org.oxygen.annotations.EventTarget
import org.oxygen.event.EventManager
import org.oxygen.event.events.Render3DEvent
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.graphics.render3d.WorldToScreen

/**
 * Phase 4 3D backend diagnostic tool (startup entry removed — register [arm] manually if needed):
 * loads the integrated world, submits filled/outlined/lines/polyline/custom-mesh primitives through
 * [WorldRenderer3D] around the camera each frame, checks batch counts / draw-call bucketing /
 * [WorldToScreen] projection, saves `screenshots/render3d-gate.png` and shuts the client down.
 */
object Render3DTest {

    private const val EXPECTED_BOXES = 2
    private const val EXPECTED_SEGMENTS = 28 + 12 // gate lines/outlines + RenderUtil.entityESPBox
    private const val EXPECTED_MESH_VERTICES = 4 + 4 + 8 + 4 // quad + additive glow + line-loop ring + triangle strip
    private const val EXPECTED_VERTICES = EXPECTED_BOXES * 24 + EXPECTED_SEGMENTS * 2 + EXPECTED_MESH_VERTICES
    private const val EXPECTED_DRAW_CALLS = 12

    private var registered = false
    private var eventRegistered = false
    private var phase = 0
    private var waitTicks = 45
    private var worldTicks = 0
    private var renderFrames = 0

    private var checks = 0
    private var failures = 0
    private var pauseOnLostFocus = true
    private var capBoxes = -1
    private var capSegments = -1
    private var capMeshVertices = -1
    private var capVertices = -1
    private var capDrawCalls = -1
    private var capUploadBytes = -1L
    private var capFrames = -1

    private var projVisible = false
    private var projBehindVisible = true
    private var projX = 0f
    private var projY = 0f
    private var projDepth = 0f
    private var projTargetX = 0f
    private var projTargetY = 0f
    private var projScaledW = 0
    private var projScaledH = 0
    private var projFrame = -1
    private var esp2dMatched = false
    private var esp2dBehindNull = false
    private var npc: net.minecraft.client.entity.EntityOtherPlayerMP? = null
    private var espCanvasFrames = 0
    private var espCanvasDrawCalls = -1
    private var espCanvasQuads = -1
    private var espCanvasTexts = -1
    private var espCanvasMapSize = 0
    private var espNpcProjected = false
    private var baseCaptured = false
    private var nametagTest: org.oxygen.module.modules.render.Nametags? = null
    private var nametagFrames = 0
    private var nametagDrawCalls = -1
    private var nametagQuads = -1
    private var nametagTexts = -1
    private var nametagEntities = 0

    private var screenshotMsg: String = "n/a"
    private var glError: Int = -1
    private var framesAtCapture = 0
    private var dummy: net.minecraft.entity.Entity? = null

    fun arm() {
        if (registered) return
        registered = true
        phase = 0
        waitTicks = 45
        worldTicks = 0
        renderFrames = 0
        checks = 0
        failures = 0
        eventRegistered = false
        val mc = Minecraft.getMinecraft()
        pauseOnLostFocus = mc.gameSettings.pauseOnLostFocus
        mc.gameSettings.pauseOnLostFocus = false
        MinecraftForge.EVENT_BUS.register(this)
        println("[Render3DTest] armed")
    }

    private fun check(name: String, condition: Boolean) {
        checks++
        if (!condition) {
            failures++
            println("[Render3DTest] FAIL $name")
        }
    }

    @EventTarget
    fun onRender3D(event: Render3DEvent) {
        if (phase != 2) return
        val mc = Minecraft.getMinecraft()
        val player = mc.thePlayer ?: return
        if (mc.theWorld == null) return
        renderFrames++

        val yaw = Math.toRadians(player.rotationYaw.toDouble())
        val pitch = Math.toRadians(player.rotationPitch.toDouble())
        val cosPitch = Math.cos(pitch)
        val fx = -Math.sin(yaw) * cosPitch
        val fy = -Math.sin(pitch)
        val fz = Math.cos(yaw) * cosPitch
        // Screen-right in world axes for the camera looking along (fx, fy, fz).
        val rx = -Math.cos(yaw)
        val rz = -Math.sin(yaw)

        val dist = 5.0
        // Camera-relative space has its origin at the viewer's feet; the camera eye sits at eyeHeight + 0.1.
        val eye = player.eyeHeight.toDouble() + 0.1
        val cx = fx * dist
        val cy = eye + fy * dist
        val cz = fz * dist

        val lx = cx + rx * -1.6
        val lz = cz + rz * -1.6
        val bx = cx + rx * 1.6
        val bz = cz + rz * 1.6

        // 1. translucent filled box, through walls (cyan)
        WorldRenderer3D.filledBox(relBox(lx, cy, lz, 1.2), 0x8833D6FF.toInt(), false)
        // 2. outlined box, through walls (yellow, 2.5px)
        WorldRenderer3D.outlinedBox(relBox(cx, cy, cz, 1.5), 0xFFFFD24D.toInt(), 2.5f, false)
        // 3. outlined box, depth tested (white, 2px)
        WorldRenderer3D.outlinedBox(relBox(bx, cy, bz, 1.2), 0xDDFFFFFF.toInt(), 2f, true)
        // 4. translucent filled box, depth tested (green)
        WorldRenderer3D.filledBox(relBox(bx, cy, bz, 1.0), 0x6618E0A0.toInt(), true)
        // 5. two plain lines with different widths (red 3px, blue 1.5px)
        WorldRenderer3D.line(cx.toFloat(), cy.toFloat(), cz.toFloat(), cx.toFloat(), (cy + 1.8).toFloat(), cz.toFloat(), 0xFFFF6B6B.toInt(), 3f, false)
        WorldRenderer3D.line(bx.toFloat(), (cy + 0.8).toFloat(), bz.toFloat(), bx.toFloat(), (cy - 0.8).toFloat(), bz.toFloat(), 0xFF8AB4FF.toInt(), 1.5f, false)
        // 6. polyline roof above the yellow box (purple, 2px, 2 segments)
        val pts = floatArrayOf(
            (cx - 1.0).toFloat(), (cy + 1.0).toFloat(), cz.toFloat(),
            cx.toFloat(), (cy + 1.6).toFloat(), cz.toFloat(),
            (cx + 1.0).toFloat(), (cy + 1.0).toFloat(), cz.toFloat()
        )
        WorldRenderer3D.polyline(pts, 3, 0xFFB388FF.toInt(), 2f, false)
        // 7. custom mesh quad above the green box (orange)
        val mesh = WorldRenderer3D.mesh(GL11.GL_QUADS, false)
        val qy = (cy + 0.9).toFloat()
        val half = 0.5
        mesh.quad(
            (bx - rx * half).toFloat(), qy, (bz - rz * half).toFloat(),
            (bx + rx * half).toFloat(), qy, (bz + rz * half).toFloat(),
            (bx + rx * half).toFloat(), qy + 0.4f, (bz + rz * half).toFloat(),
            (bx - rx * half).toFloat(), qy + 0.4f, (bz - rz * half).toFloat(),
            0xCCFF9F43.toInt()
        )
        // 9. additive-blended mesh quad (glow style, SRC_ALPHA/ONE) above the cyan box
        val glow = WorldRenderer3D.mesh(GL11.GL_QUADS, false, additive = true)
        val gy = (cy + 0.55).toFloat()
        glow.quad(
            (lx - rx * 0.8).toFloat(), gy, (lz - rz * 0.8).toFloat(),
            (lx + rx * 0.8).toFloat(), gy, (lz + rz * 0.8).toFloat(),
            (lx + rx * 0.8).toFloat(), gy + 0.5f, (lz + rz * 0.8).toFloat(),
            (lx - rx * 0.8).toFloat(), gy + 0.5f, (lz - rz * 0.8).toFloat(),
            0x33FFFFFF
        )
        // 10. line-loop ring with custom width (8 segments) below the yellow box
        val ring = WorldRenderer3D.mesh(GL11.GL_LINE_LOOP, false, lineWidth = 2.2f)
        val ringY = (cy - 0.75).toFloat()
        for (i in 0 until 8) {
            val a = i * Math.PI / 4.0
            ring.vertex((cx + Math.cos(a) * 1.2).toFloat(), ringY, (cz + Math.sin(a) * 1.2).toFloat(), 0xFFFFFFFF.toInt())
        }
        // 11. triangle strip with per-vertex alpha gradient (aura style, vertical band)
        val strip = WorldRenderer3D.mesh(GL11.GL_TRIANGLE_STRIP, false)
        val low = (cy - 0.4).toFloat()
        val high = (cy + 0.4).toFloat()
        strip.vertex((cx - rx * 0.9).toFloat(), low, (cz - rz * 0.9).toFloat(), 0x00FFAA33)
        strip.vertex((cx - rx * 0.9).toFloat(), high, (cz - rz * 0.9).toFloat(), 0xCCFFAA33.toInt())
        strip.vertex((cx + rx * 0.9).toFloat(), low, (cz + rz * 0.9).toFloat(), 0x00FFAA33)
        strip.vertex((cx + rx * 0.9).toFloat(), high, (cz + rz * 0.9).toFloat(), 0xCCFFAA33.toInt())

        if (renderFrames == 10) {
            val sr = ScaledResolution(mc)
            projScaledW = sr.scaledWidth
            projScaledH = sr.scaledHeight
            projTargetX = sr.scaledWidth / 2f
            projTargetY = sr.scaledHeight / 2f
            val out = FloatArray(3)
            projVisible = WorldToScreen.projectCameraRelInto(cx, cy, cz, out)
            projX = out[0]
            projY = out[1]
            projDepth = out[2]
            val behind = FloatArray(3)
            projBehindVisible = WorldToScreen.projectCameraRelInto(-cx, -cy, -cz, behind)
            projFrame = renderFrames
            val esp = org.oxygen.utils.render.ESP2D.convertTo2D(cx, cy, cz)
            esp2dMatched = esp != null && kotlin.math.abs(esp[0] - projX) < 0.01 &&
                kotlin.math.abs(esp[1] - projY) < 0.01 && esp[2] > 0.0 && esp[2] < 1.0
            esp2dBehindNull = org.oxygen.utils.render.ESP2D.convertTo2D(-cx, -cy, -cz) == null
        }
        // effect-pass smoke: stencil outline pass (empty body) must attach the stencil buffer,
        // populate/restore GL attribs and leave no GL error behind.
        if (renderFrames == 15) {
            org.oxygen.graphics.render3d.effects.OutlineRenderer.outline(0xFFFFFFFF.toInt(), 3f, false, Runnable { })
        }

        // 2D ESP overlay: keep the synthetic player in front of the camera and rebuild 2D bounds.
        updateNpcPosition(mc)
        org.oxygen.utils.render.ESP2D.updatePositions(mc)
        nametagTest?.updatePositionsForTest()

        // 8. production path smoke: RenderUtil.entityESPBox now submits through WorldRenderer3D
        var probe = dummy
        if (probe == null) {
            probe = net.minecraft.entity.item.EntityItem(mc.theWorld)
            probe.width = 0.8f
            probe.height = 1.0f
            dummy = probe
        }
        probe.setPosition(
            WorldToScreen.viewerX + bx + rx * 2.4,
            WorldToScreen.viewerY + cy + 0.7,
            WorldToScreen.viewerZ + bz + rz * 2.4
        )
        probe.lastTickPosX = probe.posX
        probe.lastTickPosY = probe.posY
        probe.lastTickPosZ = probe.posZ
        org.oxygen.utils.render.RenderUtil.entityESPBox(probe, java.awt.Color(255, 64, 64), event)
    }

    @EventTarget
    fun onRender2D(event: org.oxygen.event.events.Render2DEvent) {
        if (phase != 2 || npc == null) return
        val mc = Minecraft.getMinecraft()
        org.oxygen.utils.render.ESP2D.renderBox(mc)
        val st = org.oxygen.utils.render.ESP2D.stats()
        if (st.drawCalls > 0) {
            espCanvasFrames++
            espCanvasDrawCalls = st.drawCalls
            espCanvasQuads = st.quads
            espCanvasTexts = st.textDraws
            espCanvasMapSize = org.oxygen.utils.render.ESP2D.entityConvertedPointsMap.size
            espNpcProjected = npc?.let { org.oxygen.utils.render.ESP2D.entityConvertedPointsMap.containsKey(it) } == true
        }
        val nt = nametagTest
        if (nt != null) {
            nt.renderForTest(event.sr)
            val nst = nt.canvasStats()
            if (nst.drawCalls > 0) {
                nametagFrames++
                nametagDrawCalls = nst.drawCalls
                nametagQuads = nst.quads
                nametagTexts = nst.textDraws
                nametagEntities = nt.positionsCountForTest()
            }
        }
    }

    private fun spawnEspTarget(mc: Minecraft) {
        if (npc != null) return
        val player = mc.thePlayer ?: return
        val world = mc.theWorld ?: return
        val target = net.minecraft.client.entity.EntityOtherPlayerMP(
            world, com.mojang.authlib.GameProfile(java.util.UUID(0L, 0xE5B0B0L), "OxyGate")
        )
        target.health = 14f
        target.setCurrentItemOrArmor(4, net.minecraft.item.ItemStack(net.minecraft.init.Items.diamond_helmet).apply {
            setItemDamage(maxDamage / 2)
            addEnchantment(net.minecraft.enchantment.Enchantment.protection, 2)
        })
        target.setCurrentItemOrArmor(3, net.minecraft.item.ItemStack(net.minecraft.init.Items.diamond_chestplate).apply {
            setItemDamage(maxDamage / 3)
            addEnchantment(net.minecraft.enchantment.Enchantment.protection, 2)
            addEnchantment(net.minecraft.enchantment.Enchantment.unbreaking, 3)
        })
        val yaw = Math.toRadians(player.rotationYaw.toDouble())
        val dist = 5.5
        val lateral = -3.2
        val x = player.posX - Math.sin(yaw) * dist - Math.cos(yaw) * lateral
        val z = player.posZ + Math.cos(yaw) * dist - Math.sin(yaw) * lateral
        val y = player.posY + player.getEyeHeight() - 0.9
        target.setPosition(x, y, z)
        target.prevPosX = x; target.prevPosY = y; target.prevPosZ = z
        target.lastTickPosX = x; target.lastTickPosY = y; target.lastTickPosZ = z
        world.spawnEntityInWorld(target)
        npc = target
        if (nametagTest == null) nametagTest = org.oxygen.module.modules.render.Nametags()
    }

    private fun updateNpcPosition(mc: Minecraft) {
        val target = npc ?: return
        val player = mc.thePlayer ?: return
        val yaw = Math.toRadians(player.rotationYaw.toDouble())
        val dist = 5.5
        val lateral = -3.2
        val x = player.posX - Math.sin(yaw) * dist - Math.cos(yaw) * lateral
        val z = player.posZ + Math.cos(yaw) * dist - Math.sin(yaw) * lateral
        val y = player.posY + player.getEyeHeight() - 0.9
        target.setPosition(x, y, z)
        target.prevPosX = x; target.prevPosY = y; target.prevPosZ = z
        target.lastTickPosX = x; target.lastTickPosY = y; target.lastTickPosZ = z
    }

    private fun relBox(cx: Double, cy: Double, cz: Double, size: Double): AxisAlignedBB {
        val h = size / 2.0
        return AxisAlignedBB(cx - h, cy - h, cz - h, cx + h, cy + h, cz + h)
    }

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) return
        val mc = Minecraft.getMinecraft()
        try {
            when (phase) {
                0 -> {
                    if (waitTicks > 0) { waitTicks--; return }
                    println("[Render3DTest] launching world")
                    mc.launchIntegratedServer("New World", "New World", null)
                    phase = 1
                    worldTicks = 0
                }
                1 -> {
                    if (mc.theWorld != null && mc.thePlayer != null) {
                        worldTicks++
                        if (worldTicks >= 25) {
                            if (mc.currentScreen is GuiIngameMenu) mc.displayGuiScreen(null)
                            if (!eventRegistered) {
                                EventManager.register(this)
                                eventRegistered = true
                            }
                            renderFrames = 0
                            phase = 2
                        }
                    } else if (worldTicks > 600) {
                        check("world loaded", false)
                        finish(mc)
                    } else {
                        worldTicks++
                    }
                }
                2 -> {
                    // 1) snapshot the deterministic gate-only batch before spawning the synthetic player
                    if (!baseCaptured && renderFrames >= 5) {
                        val live = WorldRenderer3D.stats
                        capBoxes = live.boxes
                        capSegments = live.segments
                        capMeshVertices = live.meshVertices
                        capVertices = live.vertices
                        capDrawCalls = live.drawCalls
                        capUploadBytes = live.uploadBytes
                        capFrames = live.frames
                        baseCaptured = true
                    }
                    // 2) spawn the synthetic player so ESP2D/TargetStrafe/KillAura production paths render
                    if (baseCaptured && npc == null) spawnEspTarget(mc)
                    // 3) capture after several frames with the synthetic target on screen
                    if (baseCaptured && npc != null && renderFrames >= 25 && espCanvasFrames >= 8) {
                        framesAtCapture = renderFrames
                        glError = GL11.glGetError()
                        screenshotMsg = ScreenShotHelper.saveScreenshot(
                            mc.mcDataDir, "render3d-gate.png", mc.displayWidth, mc.displayHeight, mc.framebuffer
                        ).unformattedText
                        verify()
                        println("[Render3DTest] captured frames=$framesAtCapture baseStats=boxes=$capBoxes segments=$capSegments " +
                            "meshVertices=$capMeshVertices drawCalls=$capDrawCalls liveStats=${WorldRenderer3D.stats.summary()} " +
                            "espCanvas=${org.oxygen.utils.render.ESP2D.statsSummary()} " +
                            "nametagCanvas=${nametagTest?.canvasStats()?.summary() ?: "n/a"} glError=$glError msg=$screenshotMsg")
                        phase = 3
                        waitTicks = 5
                    }
                }
                else -> finish(mc)
            }
        } catch (t: Throwable) {
            println("[Render3DTest] FAILED ${t.javaClass.name}: ${t.message}")
            t.printStackTrace()
            finish(mc)
        }
    }

    private fun verify() {
        check("boxes==$EXPECTED_BOXES ($capBoxes)", capBoxes == EXPECTED_BOXES)
        check("segments==$EXPECTED_SEGMENTS ($capSegments)", capSegments == EXPECTED_SEGMENTS)
        check("meshVertices==$EXPECTED_MESH_VERTICES ($capMeshVertices)", capMeshVertices == EXPECTED_MESH_VERTICES)
        check("vertices==$EXPECTED_VERTICES ($capVertices)", capVertices == EXPECTED_VERTICES)
        check("drawCalls==$EXPECTED_DRAW_CALLS ($capDrawCalls)", capDrawCalls == EXPECTED_DRAW_CALLS)
        check("uploadBytes==${EXPECTED_VERTICES * 28} ($capUploadBytes)", capUploadBytes == EXPECTED_VERTICES * 28L)
        check("entityESPBox migrated into batch (segments=$EXPECTED_SEGMENTS)", capSegments == EXPECTED_SEGMENTS)
        check("frames>=12 ($capFrames)", capFrames >= 12)
        check("flushFailures==0 (${WorldRenderer3D.failureCount()})", WorldRenderer3D.failureCount() == 0)
        check("dropped==0 (${WorldRenderer3D.droppedSubmissions()})", WorldRenderer3D.droppedSubmissions() == 0)
        check("glError==0 ($glError)", glError == 0)
        check("projection valid", projVisible)
        check("center projection in screen ($projX,$projY of ${projScaledW}x$projScaledH)",
            projVisible && projX >= 0f && projX <= projScaledW && projY >= 0f && projY <= projScaledH)
        check("center projection near screen center (proj=$projX,$projY target=$projTargetX,$projTargetY)",
            projVisible && kotlin.math.abs(projX - projTargetX) <= projScaledW * 0.06f &&
                kotlin.math.abs(projY - projTargetY) <= projScaledH * 0.08f)
        check("center depth in 0..1 ($projDepth)", projDepth > 0f && projDepth < 1f)
        check("point behind camera rejected", !projBehindVisible)
        check("projection frame recorded ($projFrame)", projFrame == 10)
        check("ESP2D projection matches WorldToScreen (scaled logical)", esp2dMatched)
        check("ESP2D rejects point behind camera", esp2dBehindNull)
        check("ESP2D projected synthetic player (map=$espCanvasMapSize)", espNpcProjected)
        check("ESP2D Canvas2D overlay rendered (frames=$espCanvasFrames drawCalls=$espCanvasDrawCalls quads=$espCanvasQuads texts=$espCanvasTexts)",
            espCanvasFrames >= 5 && espCanvasDrawCalls > 0 && espCanvasQuads > 0 && espCanvasTexts > 0)
        check("Nametags projected synthetic player (entities=$nametagEntities)", nametagEntities >= 1)
        check("Nametags Canvas2D rendered (frames=$nametagFrames drawCalls=$nametagDrawCalls quads=$nametagQuads texts=$nametagTexts)",
            nametagFrames >= 5 && nametagDrawCalls > 0 && nametagQuads > 0 && nametagTexts > 0)
    }

    private fun finish(mc: Minecraft) {
        if (eventRegistered) {
            eventRegistered = false
            runCatching { EventManager.unregister(this) }
        }
        if (registered) {
            registered = false
            runCatching { MinecraftForge.EVENT_BUS.unregister(this) }
        }
        mc.gameSettings.pauseOnLostFocus = pauseOnLostFocus
        println("[Render3DTest] result=${if (failures == 0) "PASS" else "FAIL"} checks=$checks failures=$failures")
        phase = 99
        mc.shutdown()
    }
}
