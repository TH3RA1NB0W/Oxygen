package org.oxygen.injection.mixins;

import net.minecraft.client.gui.ScaledResolution;
import net.minecraftforge.client.GuiIngameForge;
import org.oxygen.gui.hud.elements.IslandHudElement;
import org.oxygen.gui.hud.elements.NativeStatusHud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GuiIngameForge.class, remap = false)
public class MixinGuiIngameForge {

    @Inject(method = "renderToolHightlight", at = @At("HEAD"), cancellable = true, remap = false)
    private void oxygen$replaceToolHighlight(ScaledResolution sr, CallbackInfo ci) {
        if (NativeStatusHud.shouldReplaceHotbar()) {
            ci.cancel();
        }
    }

    @Inject(method = "renderPlayerList", at = @At("HEAD"), cancellable = true, remap = false)
    private void oxygen$replacePlayerList(int width, int height, CallbackInfo ci) {
        if (IslandHudElement.shouldReplaceVanillaTabList()) {
            ci.cancel();
        }
    }
}
