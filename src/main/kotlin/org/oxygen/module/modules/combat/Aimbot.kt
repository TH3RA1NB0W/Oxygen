package org.oxygen.module.modules.combat

import org.oxygen.annotations.EventTarget
import org.oxygen.event.events.StrafeEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.annotations.ModuleInfo
import org.oxygen.utils.EntityUtils
import org.oxygen.utils.RandomUtils
import org.oxygen.utils.extensions.getDistanceToEntityBox
import org.oxygen.utils.rotation.RotationUtils
import org.oxygen.utils.timer.MSTimer
import org.oxygen.utils.rotation.Rotation
import kotlin.random.Random

@ModuleInfo(name = "Aimbot", category = Category.Combat)
class Aimbot : Module() {

    private val rangeValue by numberSetting("Range", 4.4, 1.0, 8.0, 0.1)
    private val turnSpeedValue by numberSetting("TurnSpeed", 2.0, 1.0, 180.0, 1.0)
    private val fovValue by numberSetting("FOV", 180.0, 1.0, 180.0, 1.0)
    private val centerValue by booleanSetting("Center", false)
    private val lockValue by booleanSetting("Lock", true)
    private val onClickValue by booleanSetting("OnClick", false)
    private val jitterValue by booleanSetting("Jitter", false)

    private val clickTimer = MSTimer()

    @EventTarget
    fun onStrafe(event: StrafeEvent) {
        if (mc.gameSettings.keyBindAttack.isKeyDown) {
            clickTimer.reset()
        }

        if (onClickValue && clickTimer.hasTimePassed(500L)) {
            return
        }

        val range = rangeValue
        val entity = mc.theWorld.loadedEntityList
            .filter {
                EntityUtils.isSelected(it, true) && mc.thePlayer.canEntityBeSeen(it) &&
                        mc.thePlayer.getDistanceToEntityBox(it) <= range && RotationUtils.getRotationDifference(it) <= fovValue
            }
            .minByOrNull { RotationUtils.getRotationDifference(it) } ?: return

        if (!lockValue && RotationUtils.isFaced(entity, range)) {
            return
        }

        val rotation = RotationUtils.limitAngleChange(
            Rotation(mc.thePlayer.rotationYaw, mc.thePlayer.rotationPitch),
            if (centerValue) {
                RotationUtils.toRotation(RotationUtils.getCenter(entity.entityBoundingBox), true)
            } else {
                RotationUtils.searchCenter(entity.entityBoundingBox, false, false, true,
                    false)?.rotation ?: return
            },
            (turnSpeedValue + Math.random()).toFloat()
        )

        rotation.toPlayer(mc.thePlayer)

        if (jitterValue) {
            val yaw = Random.nextBoolean()
            val pitch = Random.nextBoolean()
            val yawNegative = Random.nextBoolean()
            val pitchNegative = Random.nextBoolean()

            if (yaw) {
                mc.thePlayer.rotationYaw += if (yawNegative) -RandomUtils.nextFloat(0F, 1F) else RandomUtils.nextFloat(0F, 1F)
            }

            if (pitch) {
                mc.thePlayer.rotationPitch += if (pitchNegative) -RandomUtils.nextFloat(0F, 1F) else RandomUtils.nextFloat(0F, 1F)
                if (mc.thePlayer.rotationPitch > 90) {
                    mc.thePlayer.rotationPitch = 90F
                } else if (mc.thePlayer.rotationPitch < -90) {
                    mc.thePlayer.rotationPitch = -90F
                }
            }
        }
    }
}