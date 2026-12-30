package org.oxygen.module.modules.render

import net.minecraft.entity.effect.EntityLightningBolt
import net.minecraft.util.BlockPos
import org.oxygen.annotations.EventTarget
import org.oxygen.annotations.ModuleInfo
import org.oxygen.event.events.TickEvent
import org.oxygen.graphics.compat.OptifineShaders
import org.oxygen.graphics.render3d.effects.WeatherPostProcessor
import org.oxygen.module.Category
import org.oxygen.module.Module
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Client-side custom weather driven entirely by vanilla rendering:
 * - [net.minecraft.client.renderer.EntityRenderer.renderRainSnow] draws vanilla rain/snow columns
 * - `addRainParticles` spawns vanilla water-drop splashes and rain sounds
 * - thunder mode spawns client-only [EntityLightningBolt] instances (remote-world path: vanilla
 *   bolt renderer, sky flash and thunder sound only; no fire, block changes or entity damage)
 * - fog, sky, cloud and sun brightness use the same visual strength as vanilla weather
 * - OptiFine shaderpacks also read the client world's visual rain strength in `Shaders.beginRender`,
 *   so shader `rainStrength` / `wetness` uniforms (wet ground, puddles, rain darkening) follow it
 *
 * Only client visual read points are redirected through [MixinEntityRendererWeather] and
 * [MixinWorldWeather]. Real weather fields and [net.minecraft.world.World.isRaining],
 * `isRainingAt`, `isThundering` keep their actual server-weather meaning, so nothing reacts on the
 * world and server-side logic (including the integrated server) is untouched.
 */
@ModuleInfo(name = "CustomWeather", category = Category.Render)
class CustomWeather : Module() {

    private val mode by modeSetting("Mode", "Rain", arrayOf("Rain", "Snow", "Thunder"), onChanged = {
        displayName = it
        onWeatherModeChanged()
    })
    private val intensity by numberSetting("Intensity", 75.0, 10.0, 100.0, 5.0)
    private val lightningEnabled by booleanSetting(
        "Lightning", true,
        visible = { mode.equals("Thunder", true) }
    )
    private val wetGround by booleanSetting(
        "WetGround", true,
        visible = { !mode.equals("Snow", true) }
    )
    private val reflections by numberSetting(
        "Reflections", 85.0, 0.0, 100.0, 5.0,
        visible = { wetGround && !mode.equals("Snow", true) }
    )
    private val fogEffect by booleanSetting("Fog", true)
    private val fogDensity by numberSetting(
        "FogDensity", 100.0, 10.0, 250.0, 10.0,
        visible = { fogEffect }
    )
    private val fogHeight by numberSetting(
        "FogHeight", 1.5, 0.4, 4.0, 0.1,
        visible = { fogEffect }
    )

    private val rng = Random()

    private var prevRain = 0f
    private var rain = 0f
    private var prevThunder = 0f
    private var thunder = 0f
    private var lightningTimer = 0

    override fun onEnable() {
        displayName = mode
        prevRain = 0f
        rain = 0f
        prevThunder = 0f
        thunder = 0f
        lightningTimer = 40 + rng.nextInt(80)
        activeInstance = this
    }

    override fun onDisable() {
        if (activeInstance === this) activeInstance = null
        prevRain = 0f
        rain = 0f
        prevThunder = 0f
        thunder = 0f
        lightningTimer = 0
    }

    private fun onWeatherModeChanged() {
        if (activeInstance === this) lightningTimer = 20 + rng.nextInt(40)
    }

    @EventTarget
    private fun onTick(event: TickEvent) {
        prevRain = rain
        prevThunder = thunder

        val targetRain = (intensity / 100.0).toFloat().coerceIn(0f, 1f)
        rain = moveToward(rain, targetRain, STRENGTH_STEP)
        val targetThunder = if (mode.equals("Thunder", true)) 1f else 0f
        thunder = moveToward(thunder, targetThunder, STRENGTH_STEP)

        if (mode.equals("Thunder", true) && lightningEnabled) {
            if (lightningTimer > 0) lightningTimer--
            if (lightningTimer <= 0) spawnClientLightning()
        } else {
            lightningTimer = 30 + rng.nextInt(60)
        }
    }

    /**
     * Spawns a client-only vanilla lightning bolt. Because the local world is remote, vanilla's own
     * [EntityLightningBolt] only renders the bolt, plays the thunder sound and flashes the sky; its
     * fire/damage branches are guarded by `!world.isRemote` and never run here. Nothing is sent to
     * the server, so the world state is untouched.
     */
    private fun spawnClientLightning() {
        val world = world
        val player = player
        if (world == null || player == null) {
            lightningTimer = 20
            return
        }
        for (attempt in 0 until 6) {
            val angle = rng.nextDouble() * PI * 2.0
            val dist = 10.0 + rng.nextDouble() * 22.0
            val tx = player.posX + cos(angle) * dist
            val tz = player.posZ + sin(angle) * dist
            val bx = floor(tx).toInt()
            val bz = floor(tz).toInt()
            if (!world.chunkProvider.chunkExists(bx shr 4, bz shr 4)) continue
            val surface = world.getPrecipitationHeight(BlockPos(bx, 0, bz))
            world.addWeatherEffect(
                EntityLightningBolt(world, bx.toDouble(), surface.y.toDouble(), bz.toDouble())
            )
            lightningTimer = 70 + rng.nextInt(130)
            return
        }
        lightningTimer = 20
    }

    private fun moveToward(current: Float, target: Float, step: Float): Float {
        if (current < target) return min(target, current + step)
        if (current > target) return max(target, current - step)
        return target
    }

    private fun rainLerp(delta: Float): Float {
        val t = delta.coerceIn(0f, 1f)
        return prevRain + (rain - prevRain) * t
    }

    private fun thunderLerp(delta: Float): Float {
        val t = delta.coerceIn(0f, 1f)
        return prevThunder + (thunder - prevThunder) * t
    }

    /** 0.0 forces snowy vanilla columns, 1.0 forces rainy vanilla columns. */
    private fun currentForcedTemperature(): Float = if (mode.equals("Snow", true)) 0.0f else 1.0f

    companion object {
        private const val STRENGTH_STEP = 0.05f

        @Volatile
        private var activeInstance: CustomWeather? = null

        @JvmStatic
        fun isWeatherActive(): Boolean = activeInstance != null

        /** Interpolated visual rain strength in 0..1; 0 when the module is disabled. */
        @JvmStatic
        fun visualRainStrength(delta: Float): Float = activeInstance?.rainLerp(delta) ?: 0f

        /** Vanilla-style thunder strength: thunder ramp multiplied by rain strength. */
        @JvmStatic
        fun visualThunderStrength(delta: Float): Float {
            val cw = activeInstance ?: return 0f
            return cw.thunderLerp(delta) * cw.rainLerp(delta)
        }

        /** Fixed precipitation temperature for rain/snow column selection; NaN when inactive. */
        @JvmStatic
        fun forcedTemperature(): Float = activeInstance?.currentForcedTemperature() ?: Float.NaN

        /** Called at EntityRenderer.renderWorldPass HEAD (pass 2) to bind the capture FBO if needed. */
        @JvmStatic
        fun onWorldPassBegin() {
            if (OptifineShaders.isActive()) return
            val cw = activeInstance ?: return
            val rain = cw.rainLerp(1f).coerceIn(0f, 1f)
            if (rain <= 0.01f) return
            val snow = cw.mode.equals("Snow", true)
            val reflection = if (cw.wetGround && !snow) (cw.reflections / 100.0).toFloat().coerceIn(0f, 1f) else 0f
            val fog = if (cw.fogEffect) (cw.fogDensity / 100.0).toFloat().coerceIn(0f, 2.5f) else 0f
            val fogHeight = cw.fogHeight.toFloat()
            if (reflection <= 0f && fog <= 0f) return
            WeatherPostProcessor.beginCapture(rain, reflection, fog, fogHeight)
        }

        @JvmStatic
        fun onWorldPassEnd(partialTicks: Float) {
            WeatherPostProcessor.endCaptureAndComposite(partialTicks)
        }
    }
}
