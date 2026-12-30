package org.oxygen.module.modules.movement

import net.minecraft.network.Packet
import net.minecraft.network.play.client.C03PacketPlayer
import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.StepEvent
import org.oxygen.event.events.TickEvent
import org.oxygen.injection.interfaces.INetworkManager
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.modules.combat.AutoPot
import org.oxygen.utils.timer.DelayTimer

/**
 * Port of Exhibition's Step: briefly raises stepHeight to a full block while moving into a ledge and,
 * once the move has stepped up, sends the 0.42 / 0.7532 vertical position offsets that keep the
 * climb legitimate on 1.8.9 servers.
 */
@ModuleInfo(name = "Step", category = Category.Movement)
class Step : Module() {

    private val timer by booleanSetting("Timer", false)
    private val delay by numberSetting("Delay", 150.0, 0.0, 500.0, 50.0)
    private val speedCheck by booleanSetting("SpeedCheck", false)

    private val stepTimer = DelayTimer()

    private var active = false
    private var ticks = 0
    private var timerChanged = false

    override fun onEnable() {
        active = false
        ticks = 0
        timerChanged = false
        stepTimer.reset()
    }

    override fun onDisable() {
        active = false
        ticks = 0
        if (timerChanged) {
            mc.timer.timerSpeed = 1f
            timerChanged = false
        }
    }

    @EventTarget
    fun onStep(event: StepEvent) {
        if (speedCheck && Oxygen.moduleManager.getModule(Speed::class.java)?.toggle == true) return
        if (mc.gameSettings.keyBindJump.isKeyDown) return

        val autoPot = Oxygen.moduleManager.getModule(AutoPot::class.java) as? AutoPot
        if (autoPot != null && autoPot.isPotting()) {
            event.isCancelled = true
            return
        }

        val player = player ?: return
        if (!player.onGround || !player.isCollidedVertically) return
        if (!stepTimer.hasPassed(delay)) return

        if (event.stepType == StepEvent.StepType.PRE) {
            event.stepHeight = 1.0
            active = true
        } else if (active) {
            active = false
            if (timer) {
                ticks = 1
                mc.timer.timerSpeed = 0.5f
                timerChanged = true
            }
            val y = player.posY
            for (offset in RAW_OFFSETS) {
                send(C03PacketPlayer.C04PacketPlayerPosition(player.posX, y + offset, player.posZ, false))
            }
            stepTimer.reset()
        }
    }

    @EventTarget
    fun onTick(event: TickEvent) {
        if (ticks > 0) {
            ticks--
            if (ticks <= 0) {
                if (timerChanged) {
                    mc.timer.timerSpeed = 1f
                    timerChanged = false
                }
                stepTimer.reset()
            }
        }
    }

    private fun send(packet: Packet<*>) {
        val network = mc.netHandler.networkManager
        if (network is INetworkManager) {
            network.sendPacketNoEvent(packet)
        } else {
            mc.netHandler.addToSendQueue(packet)
        }
    }

    companion object {
        private val RAW_OFFSETS = doubleArrayOf(0.41999998688697815, 0.7531999805212024)
    }
}
