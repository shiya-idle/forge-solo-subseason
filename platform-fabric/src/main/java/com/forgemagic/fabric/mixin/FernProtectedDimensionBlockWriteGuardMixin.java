package com.forgemagic.fabric.mixin;

import com.forgemagic.fabric.ChristmasWorldGenerator;
import com.forgemagic.fabric.ChristmasWorldWritePermit;
import com.forgemagic.fabric.TestDimensionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public abstract class FernProtectedDimensionBlockWriteGuardMixin {
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void fern$denyProtectedDimensionBlockWrites(BlockPos pos, BlockState state, int flags,
            int recursionLeft, CallbackInfoReturnable<Boolean> cir) {
        Level level = (Level)(Object)this;
        String dimension = level.dimension().identifier().toString();
        if (TestDimensionProtection.isProtectedDimension(dimension)
                && !(ChristmasWorldWritePermit.isActive() && ChristmasWorldGenerator.DIMENSION.equals(dimension))) {
            cir.setReturnValue(false);
        }
    }
}
