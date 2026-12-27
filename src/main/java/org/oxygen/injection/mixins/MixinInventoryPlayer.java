package org.oxygen.injection.mixins;

import org.oxygen.utils.inventory.SilentHotbar;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.InventoryPlayer;
import org.spongepowered.asm.lib.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Makes the client see the slot the server was told to hold instead of the one the player
 * actually selected. Only the local player is affected.
 */
@Mixin(InventoryPlayer.class)
public class MixinInventoryPlayer {

    @Redirect(
            method = {"getCurrentItem", "decrementAnimations"},
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/entity/player/InventoryPlayer;currentItem:I",
                    opcode = Opcodes.GETFIELD
            )
    )
    private int oxygen$silentHotbar(InventoryPlayer instance) {
        Minecraft mc = Minecraft.getMinecraft();
        if (instance == null || instance.player == null || mc.thePlayer == null) {
            return instance != null ? instance.currentItem : 0;
        }

        return instance.player.getGameProfile().equals(mc.thePlayer.getGameProfile())
                ? SilentHotbar.INSTANCE.getCurrentSlot()
                : instance.currentItem;
    }
}
