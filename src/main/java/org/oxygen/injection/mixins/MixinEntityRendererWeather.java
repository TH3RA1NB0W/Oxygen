package org.oxygen.injection.mixins;

import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.util.BlockPos;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.biome.WorldChunkManager;
import org.oxygen.module.modules.render.CustomWeather;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Selects vanilla rain/snow column type (and splash particles) for the active CustomWeather mode
 * regardless of biome, while leaving the world's real weather state untouched.
 */
@Mixin(EntityRenderer.class)
public class MixinEntityRendererWeather {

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
}
