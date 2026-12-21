package org.oxygen.injection.mixins;

import org.oxygen.module.modules.render.Xray;
import org.oxygen.module.modules.movement.Phase;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumWorldBlockLayer;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;

@Mixin(Block.class)
public class MixinBlock {

    @Inject(method = "shouldSideBeRendered", at = @At("HEAD"), cancellable = true)
    private void oxygen$shouldSideBeRendered(IBlockAccess worldIn, BlockPos pos, EnumFacing side, CallbackInfoReturnable<Boolean> cir) {
        if (Xray.isActive() && Xray.isVisible((Block) (Object) this)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getAmbientOcclusionLightValue", at = @At("HEAD"), cancellable = true)
    private void oxygen$getAmbientOcclusionLightValue(CallbackInfoReturnable<Float> cir) {
        if (Xray.isActive()) {
            cir.setReturnValue(1.0F);
        }
    }

    @Inject(method = "addCollisionBoxesToList", at = @At("HEAD"))
    private void oxygen$phaseCollision(World worldIn, BlockPos pos, IBlockState state, AxisAlignedBB mask, List<AxisAlignedBB> list, Entity collidingEntity, CallbackInfo ci) {
        if (collidingEntity != null && collidingEntity == net.minecraft.client.Minecraft.getMinecraft().thePlayer) {
            Phase.modifyCollisionBox((Block) (Object) this, pos, mask, list, collidingEntity);
        }
    }

    @Inject(method = "canRenderInLayer", at = @At("HEAD"), cancellable = true, remap = false)
    private void oxygen$canRenderInLayer(EnumWorldBlockLayer layer, CallbackInfoReturnable<Boolean> cir) {
        if (Xray.isActive()) {
            Block self = (Block) (Object) this;
            if (Xray.isVisible(self)) {
                cir.setReturnValue(layer == self.getBlockLayer());
            } else {
                cir.setReturnValue(layer == EnumWorldBlockLayer.TRANSLUCENT);
            }
        }
    }
}
