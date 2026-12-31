package org.oxygen.injection.mixins;

import org.lwjgl.opengl.GL11;
import org.oxygen.gui.splash.SplashAnimation;
import net.minecraftforge.fml.client.SplashProgress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = SplashProgress.class, remap = false)
public final class MixinSplashProgress {

    @Unique
    private static int oxygen$maxTexture = 0;

    @Inject(method = "getMaxTextureSize", at = @At("HEAD"), cancellable = true, remap = false)
    private static void oxygen$fixMaxTextureSize(CallbackInfoReturnable<Integer> cir) {
        if (oxygen$maxTexture > 0) {
            cir.setReturnValue(oxygen$maxTexture);
            return;
        }
        int size = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        if (size <= 0) size = 16384;
        oxygen$maxTexture = size;
        cir.setReturnValue(size);
    }

    @Inject(method = "getBool", at = @At("HEAD"), cancellable = true, remap = false)
    private static void oxygen$configureForgeSplash(String key, boolean fallback, CallbackInfoReturnable<Boolean> cir) {
        if ("enabled".equals(key)) cir.setReturnValue(SplashAnimation.useSplashThread());
    }

    @Inject(method = "finish", at = @At("RETURN"), remap = false)
    private static void oxygen$finished(CallbackInfo ci) {
        SplashAnimation.finish();
    }
}
