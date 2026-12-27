package org.oxygen.injection.mixins;

import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.IResourceManager;
import org.oxygen.graphics.render2d.IconBridge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TextureManager.class)
public abstract class MixinTextureManager {

    @Inject(method = "onResourceManagerReload", at = @At("RETURN"))
    private void oxygen$onResourceManagerReload(IResourceManager resourceManager, CallbackInfo ci) {
        IconBridge.INSTANCE.invalidate();
    }
}
