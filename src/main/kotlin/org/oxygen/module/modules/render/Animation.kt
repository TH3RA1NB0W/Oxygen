package org.oxygen.module.modules.render

import net.minecraft.client.renderer.GlStateManager
import net.minecraft.util.MathHelper
import org.lwjgl.opengl.GL11
import org.oxygen.annotations.ModuleInfo
import org.oxygen.module.Category
import org.oxygen.module.Module
import kotlin.math.abs

@ModuleInfo(name = "Animation", category = Category.Render, noSetEnable = true)
class Animation : Module() {
    val mode = modeSetting("Mode", "Normal", arrayOf("Normal", "Exhibition", "Sigma", "1.7"))

    fun transformBlock(equipProgress: Float, swingProgress: Float) {
        when (mode.value.lowercase()) {
            "normal" -> {
                transformFirstPersonItem(equipProgress, 0.0f)
                doBlockTransformations()
                val f = MathHelper.sin(swingProgress * swingProgress * 3.1415927f)
                val f1 = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * 3.0f)
                GlStateManager.translate(0.7f, -0.4f, 1.0f)
                GlStateManager.rotate(-f * 0.0f, 0.0f, 0.0f, 0.0f)
                GlStateManager.rotate(-f1 * 30.0f, 5.0f, 0.0f, 9.0f)
            }
            "sigma" -> {
                val f = MathHelper.sin(swingProgress * swingProgress * 3.1415927f)
                transformFirstPersonItem(equipProgress * 0.5f, 0.0f)
                GlStateManager.rotate(-f * 55.0f / 2.0f, -8.0f, -0.0f, 9.0f)
                GlStateManager.rotate(-f * 45.0f, 1.0f, f / 2.0f, -0.0f)
                doBlockTransformations()
                GL11.glTranslated(1.2, 0.3, 0.5)
                GL11.glTranslatef(-1.0f, if (mc.thePlayer.isSneaking) -0.1f else -0.2f, 0.2f)
            }
            "exhibition" -> {
                val side = 1.0f
                val progress = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * Math.PI.toFloat())
                GlStateManager.translate(0.56f, -0.52f + equipProgress * -0.6f, -0.72f)
                GlStateManager.translate(side * 0.29f, -0.01f, -0.18f)
                GlStateManager.rotate(45.0f, 0.0f, 1.0f, 0.0f)
                val ySwing = MathHelper.sin(swingProgress * swingProgress * Math.PI.toFloat())
                val xzSwing = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * Math.PI.toFloat())
                GlStateManager.rotate(side * ySwing * -20.0f, 0.0f, 1.0f, 0.0f)
                GlStateManager.rotate(side * xzSwing * -20.0f, 0.0f, 0.0f, 1.0f)
                GlStateManager.rotate(side * xzSwing * -80.0f, 1.0f, 0.0f, 0.0f)
                GlStateManager.scale(0.4f, 0.4f, 0.4f)
                rotateDegrees(side * progress * -40.0f, -0.3f, 1.0f, 1.3f)
                rotateDegrees(side * progress * 50.0f, progress / 2.0f, 0.0f, 4.0f)
                rotateDegrees(side * progress * 40.0f, 1.0f, progress / 2.0f, 0.0f)
                rotateDegrees(side * progress * -20.7f, 0.3f, 0.1f, 0.4f)
                GlStateManager.scale(0.9f, 0.9f, 0.9f)
                doBlockTransformations()
            }
            "1.7" -> {
                transformFirstPersonItem(0.0f, 0.0f)
                doBlockTransformations()
                val now = System.currentTimeMillis()
                val cycle = now % 255
                val alpha = minOf(
                    255L,
                    (if (cycle > 255 / 2) abs(abs(now) % 255 - 255) else cycle) * 2
                ).toInt()
                GlStateManager.translate(0.3f, -0.0f, 0.40f)
                GlStateManager.rotate(0.0f, 0.0f, 0.0f, 1.0f)
                GlStateManager.translate(0.0f, 0.5f, 0.0f)
                GlStateManager.rotate(90.0f, 1.0f, 0.0f, -1.0f)
                GlStateManager.translate(0.6f, 0.5f, 0.0f)
                GlStateManager.rotate(-90.0f, 1.0f, 0.0f, -1.0f)
                GlStateManager.rotate(-10.0f, 1.0f, 0.0f, -1.0f)
                GlStateManager.rotate(
                    if (mc.thePlayer.isSwingInProgress) -alpha / 5.0f else 1.0f,
                    1.0f, -0.0f, 1.0f
                )
            }
        }
    }

    private fun transformFirstPersonItem(equipProgress: Float, swingProgress: Float) {
        GlStateManager.translate(0.56f, -0.52f, -0.71999997f)
        GlStateManager.translate(0.0f, equipProgress * -0.6f, 0.0f)
        GlStateManager.rotate(45.0f, 0.0f, 1.0f, 0.0f)
        val f = MathHelper.sin(swingProgress * swingProgress * Math.PI.toFloat())
        val f1 = MathHelper.sin(MathHelper.sqrt_float(swingProgress) * Math.PI.toFloat())
        GlStateManager.rotate(f * -20.0f, 0.0f, 1.0f, 0.0f)
        GlStateManager.rotate(f1 * -20.0f, 0.0f, 0.0f, 1.0f)
        GlStateManager.rotate(f1 * -80.0f, 1.0f, 0.0f, 0.0f)
        GlStateManager.scale(0.4f, 0.4f, 0.4f)
    }

    private fun rotateDegrees(angle: Float, axisX: Float, axisY: Float, axisZ: Float) {
        val length = MathHelper.sqrt_float(axisX * axisX + axisY * axisY + axisZ * axisZ)
        if (length <= 1.0e-6f) return
        GlStateManager.rotate(angle, axisX / length, axisY / length, axisZ / length)
    }

    private fun doBlockTransformations() {
        GlStateManager.translate(-0.5f, 0.2f, 0.0f)
        GlStateManager.rotate(30.0f, 0.0f, 1.0f, 0.0f)
        GlStateManager.rotate(-80.0f, 1.0f, 0.0f, 0.0f)
        GlStateManager.rotate(60.0f, 0.0f, 1.0f, 0.0f)
    }
}
