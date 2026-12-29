package org.oxygen.injection.mixins;

import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.RenderGlobal;
import org.oxygen.module.modules.render.CustomWeather;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Visual-only rain strength for the sun/moon alpha fade in vanilla sky rendering. */
@Mixin(RenderGlobal.class)
public class MixinRenderGlobalWeather {

    @Redirect(
        method = "renderSky(FI)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getRainStrength(F)F")
    )
    private float oxygen$skySunRain(WorldClient world, float delta) {
        if (CustomWeather.isWeatherActive()) return CustomWeather.visualRainStrength(delta);
        return world.getRainStrength(delta);
    }
}
