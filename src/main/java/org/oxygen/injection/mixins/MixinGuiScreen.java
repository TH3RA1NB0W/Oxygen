package org.oxygen.injection.mixins;

import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.io.IOException;

@Mixin(GuiScreen.class)
public abstract class MixinGuiScreen {

    @Shadow
    protected abstract void keyTyped(char typedChar, int keyCode) throws IOException;

    /** LWJGL 2 emits committed IME text as KEY_NONE events with a false key state. */
    @Inject(method = "handleKeyboardInput", at = @At("HEAD"), cancellable = true)
    private void oxygen$committedText(CallbackInfo ci) throws IOException {
        char character = Keyboard.getEventCharacter();
        if (!Keyboard.getEventKeyState() && Keyboard.getEventKey() == Keyboard.KEY_NONE
                && character >= 32 && character != 127) {
            keyTyped(character, Keyboard.KEY_NONE);
            ci.cancel();
        }
    }

}
