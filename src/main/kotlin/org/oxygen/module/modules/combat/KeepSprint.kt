package org.oxygen.module.modules.combat

import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.Category
import org.oxygen.module.Module

@ModuleInfo(name = "KeepSprint", category = Category.Combat)
object KeepSprint : Module() {

    val motionAfterAttackOnGround by numberSetting("MotionAfterAttackOnGround", 0.6, 0.0, 1.0, 0.05)
    val motionAfterAttackInAir by numberSetting("MotionAfterAttackInAir", 0.6, 0.0, 1.0, 0.05)

    @JvmStatic
    fun isActive(): Boolean = toggle

    @JvmStatic
    fun motionAfterAttack(onGround: Boolean): Double =
        if (onGround) motionAfterAttackOnGround else motionAfterAttackInAir
}
