package org.oxygen.injection.mixins;

import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManager;
import org.oxygen.module.modules.render.CustomWeather;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Drives vanilla weather visuals (rain/snow columns, ground splashes, rain sound, fog darkening)
 * from CustomWeather without changing world weather fields or isRaining/isRainingAt results.
 */
@Mixin(EntityRenderer.class)
public class MixinEntityRendererWeather {

    @Redirect(
        method = "renderRainSnow",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getRainStrength(F)F")
    )
    private float oxygen$snowRain(WorldClient world, float delta) {
        if (CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "renderRainSnow",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/BiomeGenBase;canRain()Z")
    )
    private boolean oxygen$snowCanRain(BiomeGenBase biome) {
        if (CustomWeather.isWeatherActive()) return true;
        return biome.canRain();
    }

    @Redirect(
        method = "renderRainSnow",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/WorldChunkManager;getTemperatureAtHeight(FI)F")
    )
    private float oxygen$snowTemperature(WorldChunkManager manager, float temperature, int height) {
        float forced = CustomWeather.forcedTemperature();
        if (!Float.isNaN(forced)) return forced;
        return manager.getTemperatureAtHeight(temperature, height);
    }

    @Redirect(
        method = "addRainParticles",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getRainStrength(F)F")
    )
    private float oxygen$splashRain(WorldClient world, float delta) {
        if (CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "addRainParticles",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/BiomeGenBase;canRain()Z")
    )
    private boolean oxygen$splashCanRain(BiomeGenBase biome) {
        if (CustomWeather.isWeatherActive()) return true;
        return biome.canRain();
    }

    @Redirect(
        method = "addRainParticles",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/biome/BiomeGenBase;getFloatTemperature(Lnet/minecraft/util/BlockPos;)F")
    )
    private float oxygen$splashTemperature(BiomeGenBase biome, BlockPos pos) {
        float forced = CustomWeather.forcedTemperature();
        if (!Float.isNaN(forced)) return forced;
        return biome.getFloatTemperature(pos);
    }

    @Redirect(
        method = "updateFogColor",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getRainStrength(F)F")
    )
    private float oxygen$fogRain(World world, float delta) {
        if (CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "updateFogColor",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getThunderStrength(F)F")
    )
    private float oxygen$fogThunder(World world, float delta) {
        if (CustomWeather.isWeatherActive()) return CustomWeather.visualThunderStrength(delta);
        return world.getThunderStrength(delta);
    }
}
