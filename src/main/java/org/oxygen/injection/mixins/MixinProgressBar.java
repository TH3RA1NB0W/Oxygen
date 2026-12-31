package org.oxygen.injection.mixins;

import net.minecraftforge.fml.common.ProgressManager;
import org.oxygen.gui.splash.SplashAnimation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ProgressManager.ProgressBar.class, remap = false)
public abstract class MixinProgressBar {

    @Inject(method = "step(Ljava/lang/String;)V", at = @At("RETURN"), remap = false)
    private void oxygen$pumpOnStepString(String message, CallbackInfo ci) {
        SplashAnimation.pump();
    }

    @Inject(method = "step(Ljava/lang/Class;[Ljava/lang/String;)V", at = @At("RETURN"), remap = false)
    private void oxygen$pumpOnStepClass(Class<?> clazz, String[] message, CallbackInfo ci) {
        SplashAnimation.pump();
    }
}
