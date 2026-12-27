package org.oxygen.gate

import net.minecraft.client.Minecraft
import net.minecraft.util.ScreenShotHelper
import net.minecraftforge.common.MinecraftForge
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent
import net.minecraftforge.fml.common.gameevent.TickEvent
import org.oxygen.module.modules.client.ClickGui

/** Manual probe (startup entry removed): load the existing world, open ClickGui, capture the Jello full-screen blur. */
object WorldBlurProbe {
    private var registered = false
    private var waitTicks = 25
    private var phase = 0
    private var worldTicks = 0

    fun arm() {
        if (registered) return
        registered = true
        MinecraftForge.EVENT_BUS.register(this)
        println("[WorldBlurProbe] armed")
    }

    @SubscribeEvent
    fun onClientTick(event: TickEvent.ClientTickEvent) {
        if (event.phase != TickEvent.Phase.END) return
        if (waitTicks > 0) {
            waitTicks--
            return
        }
        val mc = Minecraft.getMinecraft()
        try {
            when (phase) {
                0 -> {
                    println("[WorldBlurProbe] launching world")
                    mc.launchIntegratedServer("New World", "New World", null)
                    phase = 1
                    waitTicks = 10
                }
                1 -> {
                    if (mc.theWorld != null && mc.thePlayer != null) {
                        worldTicks++
                        if (worldTicks == 30) {
                            println("[WorldBlurProbe] world ready, opening ClickGui")
                            ScreenShotHelper.saveScreenshot(mc.mcDataDir, "probe-world-before.png", mc.displayWidth, mc.displayHeight, mc.framebuffer)
                            mc.displayGuiScreen(ClickGui.gui)
                            phase = 2
                            waitTicks = 25
                        }
                    }
                }
                2 -> {
                    ScreenShotHelper.saveScreenshot(mc.mcDataDir, "probe-jello.png", mc.displayWidth, mc.displayHeight, mc.framebuffer)
                    println("[WorldBlurProbe] captured stats=${ClickGui.gui.lastStats}")
                    mc.displayGuiScreen(null)
                    phase = 3
                    waitTicks = 5
                }
                else -> {
                    println("[WorldBlurProbe] done")
                    mc.shutdown()
                    phase = 99
                }
            }
        } catch (t: Throwable) {
            println("[WorldBlurProbe] FAILED $t")
            t.printStackTrace()
            mc.shutdown()
        }
    }
}
