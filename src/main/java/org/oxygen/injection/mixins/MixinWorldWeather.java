package org.oxygen.injection.mixins;

import net.minecraft.world.World;
import org.oxygen.module.modules.render.CustomWeather;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Visual-only rain/thunder strength redirection for sky colour, cloud colour and sun brightness.
 * Only applied on the client world (isRemote); the integrated server's WorldServer is untouched.
 */
@Mixin(World.class)
public class MixinWorldWeather {

    @Redirect(
        method = "getSunBrightnessFactor",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getRainStrength(F)F")
    )
    private float oxygen$sunFactorRain(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "getSunBrightnessFactor",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getThunderStrength(F)F")
    )
    private float oxygen$sunFactorThunder(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualThunderStrength(delta);
        return world.getThunderStrength(delta);
    }

    @Redirect(
        method = "getSunBrightnessBody",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getRainStrength(F)F")
    )
    private float oxygen$sunBodyRain(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "getSunBrightnessBody",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getThunderStrength(F)F")
    )
    private float oxygen$sunBodyThunder(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualThunderStrength(delta);
        return world.getThunderStrength(delta);
    }

    @Redirect(
        method = "getSkyColorBody",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getRainStrength(F)F")
    )
    private float oxygen$skyRain(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "getSkyColorBody",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getThunderStrength(F)F")
    )
    private float oxygen$skyThunder(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualThunderStrength(delta);
        return world.getThunderStrength(delta);
    }

    @Redirect(
        method = "drawCloudsBody",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getRainStrength(F)F")
    )
    private float oxygen$cloudRain(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }

    @Redirect(
        method = "drawCloudsBody",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;getThunderStrength(F)F")
    )
    private float oxygen$cloudThunder(World world, float delta) {
        if (world.isRemote && CustomWeather.isWeatherActive()) return CustomWeather.visualThunderStrength(delta);
        return world.getThunderStrength(delta);
    }
}
