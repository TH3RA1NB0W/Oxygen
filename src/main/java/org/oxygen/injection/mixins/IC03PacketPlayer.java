package org.oxygen.injection.mixins;

import net.minecraft.network.play.client.C03PacketPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(C03PacketPlayer.class)
public interface IC03PacketPlayer {

    @Accessor("x")
    void oxygen$setX(double value);

    @Accessor("y")
    void oxygen$setY(double value);

    @Accessor("z")
    void oxygen$setZ(double value);
}
