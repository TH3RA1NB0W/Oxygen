package org.oxygen.module.modules.movement

import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.MotionEvent
import org.oxygen.event.events.MoveEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.modules.world.Scaffold
import org.oxygen.utils.MoveUtils

@ModuleInfo(name = "AutoJump", category = Category.Movement)
class AutoJump: Module() {

    @EventTarget
    fun onMotion(event: MotionEvent) {
        val scaffold = Oxygen.moduleManager.getModule(Scaffold::class.java) as Scaffold
        val speed = Oxygen.moduleManager.getModule(Speed::class.java) as Speed
        if (!scaffold.toggle && !speed.toggle) {
            if (inGame && MoveUtils.isMoving() && player!!.onGround &&
                !player!!.isSneaking && !player!!.isInWater && !player!!.isInLava) {
                player!!.jump()
            }
        }
    }

}