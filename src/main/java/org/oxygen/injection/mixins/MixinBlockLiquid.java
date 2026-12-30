package org.oxygen.injection.mixins;

import net.minecraft.block.BlockLiquid;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.world.World;
import org.oxygen.module.modules.movement.Jesus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Jesus: vanilla liquid blocks report a null collision box (so entities sink in). While the module is
 * walking on liquid, hand back a full-block box under the player's feet so they stand on the surface.
 */
@Mixin(BlockLiquid.class)
public class MixinBlockLiquid {

    @Inject(method = "getCollisionBoundingBox", at = @At("RETURN"), cancellable = true)
    private void oxygen$jesusLiquidCollision(World worldIn, BlockPos pos, IBlockState state, CallbackInfoReturnable<AxisAlignedBB> cir) {
        AxisAlignedBB original = cir.getReturnValue();
        AxisAlignedBB modified = Jesus.modifyLiquidCollision(pos, original);
        if (modified != original) {
            cir.setReturnValue(modified);
        }
    }
}
