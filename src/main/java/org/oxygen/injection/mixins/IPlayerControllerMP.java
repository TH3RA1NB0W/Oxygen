package org.oxygen.injection.mixins;

import net.minecraft.client.multiplayer.PlayerControllerMP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(PlayerControllerMP.class)
public interface IPlayerControllerMP {

    @Invoker("syncCurrentPlayItem")
    void oxygen$syncCurrentPlayItem();

    /**
     * `PlayerControllerMP.currentPlayerItem` is the client's record of the slot the server holds.
     * `syncCurrentPlayItem` only sends a C09 when the real slot differs from it, so anything that
     * sends a raw C09 has to update it or the vanilla re-sync will believe it is already in step.
     */
    @Accessor("currentPlayerItem")
    void oxygen$setCurrentPlayerItem(int slot);
}
