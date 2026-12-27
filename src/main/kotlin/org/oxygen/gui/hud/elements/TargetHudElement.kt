package org.oxygen.gui.hud.elements

import net.minecraft.client.gui.ScaledResolution
import org.oxygen.gui.hud.HudElement

object TargetHudElement : HudElement("targethud", "TargetHUD", 0f, 0f, defaultVisible = true) {

    val side by modeSetting("Side", "Right", arrayOf("Right", "Left"))
    val scale by numberSetting("Scale", 1.0, 0.5, 1.5, 0.05)
    val linger by numberSetting("Linger", 0.3, 0.0, 2.0, 0.05)
    val frosted by booleanSetting("FrostedGlass", true)
    val showHealth by booleanSetting("ShowHealth", true)
    val hitAnimation by booleanSetting("HitAnimation", true)
    val hitParticles by booleanSetting("HitParticles", true)
    val particleAmount by numberSetting("ParticleAmount", 1.2, 0.0, 3.0, 0.1)
    val burstForce by numberSetting("BurstForce", 1.0, 0.2, 2.5, 0.05)

    private val renderer = TargetHudRenderer(this)

    override val layoutEditable: Boolean get() = false

    override fun render(sr: ScaledResolution): Boolean = renderer.render(sr)
}
