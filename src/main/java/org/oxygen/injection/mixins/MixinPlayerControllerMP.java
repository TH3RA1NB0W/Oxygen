package org.oxygen.injection.mixins;

import org.oxygen.Oxygen;
import org.oxygen.event.events.AttackEvent;
import org.oxygen.event.events.ClientSlotChangeEvent;
import org.oxygen.module.modules.combat.Reach;
import org.oxygen.utils.inventory.SilentHotbar;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.world.WorldSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PlayerControllerMP.class)
public class MixinPlayerControllerMP {

    @Shadow
    private WorldSettings.GameType currentGameType;

    @Inject(method = "attackEntity",at = @At("HEAD"))
    private void attackEntity(EntityPlayer p_attackEntity_1_, Entity p_attackEntity_2_, CallbackInfo ci) {
        new AttackEvent(p_attackEntity_2_).call();
    }

    @Inject(method = "getBlockReachDistance", at = @At("HEAD"), cancellable = true)
    private void getBlockReachDistance(CallbackInfoReturnable<Float> cir) {
        if (Oxygen.INSTANCE.moduleManager.getModule("Reach").getToggle()) {
            cir.setReturnValue(Reach.getReach() + 1.5f);
        }
    }

    /**
     * Lets SilentHotbar rewrite which slot actually gets synced, so the vanilla sync can be used
     * as the single place that talks to the server about the held slot.
     */
    @Redirect(
            method = "syncCurrentPlayItem",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/entity/player/InventoryPlayer;currentItem:I"
            )
    )
    private int oxygen$silentHotbarSync(InventoryPlayer instance) {
        int prevSlot = instance.currentItem;
        int serverSlot = SilentHotbar.INSTANCE.getCurrentSlot();

        ClientSlotChangeEvent event = new ClientSlotChangeEvent(prevSlot, serverSlot);
        event.call();

        return event.getModifiedSlot();
    }

}
