package org.oxygen.injection.mixins;

import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import org.oxygen.graphics.render3d.effects.WeatherPostProcessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the no-shader weather post-process owns the world frame (wet ground reflections), vanilla's
 * circular contact-shadow disc (drawn by {@code Render.renderShadow} with a radial gradient texture)
 * is baked into the captured colour buffer. Wet reflection then partially washes it out, leaving a
 * round "untouched" patch under entities (e.g. the player's feet). Skipping the shadow draw during
 * the capture keeps the wet ground uniform; it is restored automatically once the capture stops.
 */
@Mixin(Render.class)
public abstract class MixinRenderEntityShadow {

    @Inject(method = "renderShadow", at = @At("HEAD"), cancellable = true)
    private void oxygen$skipShadowDuringWeatherCapture(Entity entityIn, double x, double y, double z,
                                                       float shadowAlpha, float partialTicks, CallbackInfo ci) {
        if (WeatherPostProcessor.isShadowSuppressed()) {
            ci.cancel();
        }
    }
}
