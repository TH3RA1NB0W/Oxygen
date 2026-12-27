package org.oxygen.injection.mixins;

import net.minecraft.entity.Entity;
import org.oxygen.Oxygen;
import org.oxygen.module.modules.render.ItemPhysic;
import org.oxygen.utils.ClientPhysic;
import net.minecraft.client.renderer.entity.RenderEntityItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderEntityItem.class )
public class MixinRenderEntityItem {

	@Inject(method = "doRender*", at = {@At("HEAD")}, cancellable = true)
	public void doRender(@Coerce Entity entity, double x, double y, double z, float entityYaw, float partialTicks, CallbackInfo ci)
    {
    	if(Oxygen.moduleManager.getModule(ItemPhysic.class).getToggle()) {
    		ci.cancel();
    		ClientPhysic.doRenderItemPhysic(entity, x, y, z, entityYaw, partialTicks);
    	}
    }
}
