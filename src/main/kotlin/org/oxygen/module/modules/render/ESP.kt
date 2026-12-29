package org.oxygen.module.modules.render

import org.oxygen.Oxygen
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.Render2DEvent
import org.oxygen.event.events.Render3DEvent
import org.oxygen.module.Category
import org.oxygen.module.Module
import org.oxygen.module.modules.client.Client
import org.oxygen.utils.EntityUtils.isSelected
import org.oxygen.utils.render.ColorUtils
import org.oxygen.utils.render.ESP2D
import org.oxygen.graphics.render3d.WorldRenderer3D
import org.oxygen.utils.render.RenderUtil
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase
import java.awt.Color

@ModuleInfo(name = "ESP", category = Category.Render)
class ESP : Module() {

    private val mode by modeSetting("Mode", "Glow", arrayOf("Box", "2D", "Outline", "Glow"))
    private var glowColor = Color.WHITE
    private val customGlowColor by colorSetting("CustomGlowColor", Color.WHITE.rgb, allowAlpha = false,
        visible = {
            glowColors.equals("custom", true)
        },
        onChanged = { value ->
            glowColor = Color(value, true)
        })

    private val glowColors by modeSetting("GlowColor", "White", ColorUtils.defaultColors.keys.toTypedArray(),
        onChanged = { value -> run {
            if (!value.equals("custom", true)) {
                glowColor = ColorUtils.defaultColors[value]
            }
        }})
    private val glowOpacity by numberSetting("GlowOpacity", 100.0, 5.0, 100.0, 5.0, { mode.equals("Glow", true) })
    private val glowRadius by numberSetting("GlowRadius", 5.0, 2.0, 16.0, 1.0, { mode.equals("Glow", true) })
    val healthColor by modeSetting("HPColor", "Health", arrayOf("Health", "Static"))
    val health by booleanSetting("HPBar", true)
    val armor by booleanSetting("Armor", true)
    val box by booleanSetting("Box", true)
    val tags by booleanSetting("Tags", true)

    @EventTarget
    fun onRender(event: Render3DEvent) {
        this.displayName = this.mode
        if (this.mode.equals("Box", ignoreCase = true)) {
            this.doBoxESP(event)
        }
        if (this.mode.equals("2D", ignoreCase = true)) {
            ESP2D.updatePositions(mc)
        }
        if (this.mode.equals("Outline", ignoreCase = true)) {
            outLineESP(event)
        }
        if (this.mode.equals("Glow", ignoreCase = true)) {
            glowESP(event)
        }
    }

    @EventTarget
    fun onRender(event: Render2DEvent) {
        if (this.mode.equals("2D", ignoreCase = true)) {
            ESP2D.renderBox(mc)
        }
    }

    private fun outLineESP(event: Render3DEvent) {
        for (o in this.mc.theWorld.loadedEntityList) {
            if (isSelected(o, false)) {
                WorldRenderer3D.outlineEntity(o, event.partialTicks, Color.WHITE.rgb)
            }
        }
    }

    private fun glowESP(event: Render3DEvent) {
        val opacity = (glowOpacity.toFloat() / 100f).coerceIn(0f, 1f)
        val radius = glowRadius.toFloat()
        val targets = ArrayList<Entity>()
        for (o in this.mc.theWorld.loadedEntityList) {
            if (isSelected(o, false)) {
                targets.add(o)
            }
        }
        if (targets.isEmpty()) {
            return
        }
        WorldRenderer3D.glowEntities(targets, event.partialTicks, glowColor.rgb, radius, opacity)
    }

    private fun doBoxESP(event: Render3DEvent) {
        val client = Oxygen.moduleManager.getModule("Client") as? Client
        for (o in this.mc.theWorld.loadedEntityList) {
            if (isSelected(o, false)) {
                if (o is EntityLivingBase && o.hurtTime > 0) {
                    RenderUtil.entityESPBox(o, Color(255, 0, 0), event)
                } else if (o.isInvisible && client?.targetEnabled("Invisibles") == true) {
                    RenderUtil.entityESPBox(o, Color(255, 255, 0), event)
                } else {
                    RenderUtil.entityESPBox(o, Color(255, 255, 255), event)
                }
            }
        }
    }

    companion object {
        @JvmField
        var espColours: Color = Color.GRAY
        @JvmField
        var healthColors: Color = Color.GREEN
    }
}
