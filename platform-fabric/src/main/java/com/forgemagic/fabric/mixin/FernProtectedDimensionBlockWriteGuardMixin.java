package com.forgemagic.fabric.mixin;

import com.forgemagic.fabric.TestDimensionProtection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Keeps protected preview and arena dimensions read-only for all block-state writes,
 * including changes initiated by explosions, fire, fluids, pistons, and redstone.
 */
@Mixin(Level.class)
public abstract class FernProtectedDimensionBlockWriteGuardMixin {
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void fern$denyProtectedDimensionBlockWrites(
            BlockPos pos,
            BlockState state,
            int flags,
            int recursionLeft,
            CallbackInfoReturnable<Boolean> cir
    ) {
        Level level = (Level) (Object) this;
        if (TestDimensionProtection.isProtectedDimension(level.dimension().identifier().toString())) {
            cir.setReturnValue(false);
        }
    }
}
