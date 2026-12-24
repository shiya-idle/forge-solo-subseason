package com.forgemagic.fabric;

import net.fabricmc.fabric.api.block.v1.FluidFlowEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.api.ModInitializer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.monster.Enemy;

import java.util.Set;

/**
 * Read-only protection for imported map previews and Class Change Arena.
 * Also prevents hostile entities from spawning or loading in these dimensions.
 */
public final class TestDimensionProtection implements ModInitializer {
    private static final Set<String> PROTECTED_DIMENSIONS = Set.of(
            "fern:forge_village_test",
            "fern:forge_christmas_test",
            "fern:forge_class_arena"
    );

    @Override
    public void onInitialize() {
        AttackBlockCallback.EVENT.register((player, world, hand, pos, direction) ->
                isProtected(world) ? InteractionResult.FAIL : InteractionResult.PASS);

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) ->
                !isProtected(world));

        UseBlockCallback.EVENT.register((player, world, hand, hit) ->
                isProtected(world) ? InteractionResult.FAIL : InteractionResult.PASS);

        UseItemCallback.EVENT.register((player, world, hand) ->
                isProtected(world) ? InteractionResult.FAIL : InteractionResult.PASS);

        UseEntityCallback.EVENT.register((player, world, hand, entity, hit) ->
                isProtected(world) ? InteractionResult.FAIL : InteractionResult.PASS);

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) ->
                isProtected(world) ? InteractionResult.FAIL : InteractionResult.PASS);

        FluidFlowEvents.ALLOW.register((fluid, level, pos) ->
                !(level instanceof net.minecraft.world.level.Level world) || !isProtected(world));

        ServerEntityEvents.ALLOW_LOAD.register((entity, world, spawnReason, loadedFromDisk) ->
                !isProtected(world) || !(entity instanceof Enemy));
    }

    private static boolean isProtected(net.minecraft.world.level.Level world) {
        return isProtectedDimension(world.dimension().identifier().toString());
    }

    public static boolean isProtectedDimension(String dimensionId) {
        return dimensionId != null && PROTECTED_DIMENSIONS.contains(dimensionId);
    }
}
