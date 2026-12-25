package com.forgemagic.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import java.nio.file.Path;

/** Fabric entrypoint for the Tomat wallet and persistent ledger. */
public final class TomatEconomyEntrypoint implements ModInitializer {
    private static volatile TomatLedger ledger;

    static TomatLedger currentLedger() { return ledger; }

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
        ServerLifecycleEvents.SERVER_STARTED.register(this::startServices);
    }

    private void startServices(MinecraftServer server) {
        ledger = new TomatLedger(Path.of("config", "forge-tomat-ledger.properties"));
        ForgeSoloFabric.LOGGER.info("Tomat wallet and ledger ready");
    }

    private void registerCommands(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("wallet").executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            TomatLedger current = ledger;
            if (current == null) { player.sendSystemMessage(Component.literal("§cTomat wallet is not ready yet.")); return 0; }
            player.sendSystemMessage(Component.literal("§6Tomat Wallet §8— §f" + TomatMoney.format(current.balance(player.getUUID()))
                    + " §7(centavo balances are stored as whole integers)"));
            return 1;
        }));

        dispatcher.register(Commands.literal("tomats").executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            TomatLedger current = ledger;
            if (current == null) return 0;
            player.sendSystemMessage(Component.literal("§6" + TomatMoney.format(current.balance(player.getUUID()))));
            return 1;
        }));
    }
}
