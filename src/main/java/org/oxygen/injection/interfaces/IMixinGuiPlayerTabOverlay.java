package org.oxygen.injection.interfaces;

import net.minecraft.util.IChatComponent;

/** Accessor implemented by the player tab overlay mixin for Island's custom TabList card. */
public interface IMixinGuiPlayerTabOverlay {
    IChatComponent getOxygenHeader();

    IChatComponent getOxygenFooter();
}
