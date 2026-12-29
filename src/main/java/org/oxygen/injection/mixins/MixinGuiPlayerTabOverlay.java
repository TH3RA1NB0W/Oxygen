package org.oxygen.injection.mixins;

import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.util.IChatComponent;
import org.oxygen.injection.interfaces.IMixinGuiPlayerTabOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(GuiPlayerTabOverlay.class)
public interface MixinGuiPlayerTabOverlay extends IMixinGuiPlayerTabOverlay {

    @Override
    @Accessor("header")
    IChatComponent getOxygenHeader();

    @Override
    @Accessor("footer")
    IChatComponent getOxygenFooter();
}
