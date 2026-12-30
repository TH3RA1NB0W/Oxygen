package org.oxygen.injection.mixins;

import net.minecraft.world.World;
import org.oxygen.module.modules.render.CustomWeather;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(World.class)
public class MixinWorldWeather {

    @Shadow
    @Final
    public boolean isRemote;

    @Shadow
    public float rainingStrength;

    @Shadow
    public float thunderingStrength;

    @Inject(method = "getRainStrength", at = @At("HEAD"), cancellable = true)
    private void oxygen$getRainStrength(float delta, CallbackInfoReturnable<Float> cir) {
        if (this.isRemote && CustomWeather.isWeatherActive()) {
            cir.setReturnValue(CustomWeather.visualRainStrength(delta));
        }
    }

    @Inject(method = "getThunderStrength", at = @At("HEAD"), cancellable = true)
    private void oxygen$getThunderStrength(float delta, CallbackInfoReturnable<Float> cir) {
        if (this.isRemote && CustomWeather.isWeatherActive()) {
            cir.setReturnValue(CustomWeather.visualThunderStrength(delta));
        }
    }

    @Inject(method = "isRaining", at = @At("HEAD"), cancellable = true)
    private void oxygen$isRaining(CallbackInfoReturnable<Boolean> cir) {
        if (this.isRemote && CustomWeather.isWeatherActive()) {
            // Vanilla getRainStrength(1.0F) == rainingStrength; keep real weather semantics.
            cir.setReturnValue((double) this.rainingStrength > 0.2D);
        }
    }

    @Inject(method = "isThundering", at = @At("HEAD"), cancellable = true)
    private void oxygen$isThundering(CallbackInfoReturnable<Boolean> cir) {
        if (this.isRemote && CustomWeather.isWeatherActive()) {
            // Vanilla getThunderStrength(1.0F) == thunderingStrength * rainingStrength.
            cir.setReturnValue((double) (this.thunderingStrength * this.rainingStrength) > 0.9D);
        }
    }
}
