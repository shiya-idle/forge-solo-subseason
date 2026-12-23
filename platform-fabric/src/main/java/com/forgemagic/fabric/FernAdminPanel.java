package com.forgemagic.fabric;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Map;

/** Small operator-only, server-authoritative item and freebie panel. */
public final class FernAdminPanel {
    private static final Map<String, Item> ITEMS = Map.of(
            "diamond", Items.DIAMOND,
            "emerald", Items.EMERALD,
            "iron", Items.IRON_INGOT,
            "gold", Items.GOLD_INGOT,
            "bread", Items.BREAD,
            "golden_apple", Items.GOLDEN_APPLE
    );

    private FernAdminPanel() { }

    public static boolean allowed(ServerPlayer player) {
        return ForgeSoloFabric.isAdmin(player);
    }

    public static int open(ServerPlayer admin) {
        if (!allowed(admin)) return denied(admin);
        var players = admin.level().getServer().getPlayerList().getPlayers();
        if (BedrockCompatibility.isBedrockPlayer(admin.getUUID())) {
            List<ServerPlayer> targets = List.copyOf(players);
            List<String> names = targets.stream().map(ServerPlayer::getName).map(Component::getString).toList();
            var labels = new java.util.ArrayList<>(names);
            labels.add("FREEBIE FOR EVERYONE");
            labels.add("CLOSE");
            return BedrockFormService.showButtons(admin, "FERN ADMIN PANEL",
                    "Operator tools · grants are recorded in the server log.", labels, index -> {
                        if (!allowed(admin)) { denied(admin); return; }
                        if (index >= 0 && index < targets.size()) chooseItem(admin, targets.get(index).getUUID());
                        else if (index == targets.size()) confirmFreebie(admin);
                    }) ? 1 : 0;
        }
        admin.sendSystemMessage(Component.literal("§6§lFERN ADMIN PANEL §8— §7Operator"));
        for (ServerPlayer target : players) {
            String name = target.getName().getString();
            admin.sendSystemMessage(Component.literal("§e" + name + " §8— choose a grant:"));
            for (String item : ITEMS.keySet().stream().sorted().toList()) {
                int amount = item.equals("golden_apple") ? 4 : 16;
                admin.sendSystemMessage(Component.literal("  §a[ " + item + " ×" + amount + " ]")
                        .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand(
                                "/fern admin give " + name + " " + item + " " + amount))));
            }
        }
        admin.sendSystemMessage(Component.literal("§a[ FREEBIE FOR EVERYONE ]")
                .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/fern admin freebie"))));
        admin.sendSystemMessage(Component.literal("§7Use /fern admin give <online-player> <item> [amount] (1–2304)."));
        return 1;
    }

    private static void chooseItem(ServerPlayer admin, java.util.UUID targetId) {
        ServerPlayer target = admin.level().getServer().getPlayerList().getPlayer(targetId);
        if (target == null) {
            admin.sendSystemMessage(Component.literal("§cThat player is no longer online."));
            return;
        }
        String targetName = target.getName().getString();
        List<String> items = List.of("diamond", "emerald", "iron", "gold", "bread", "golden_apple");
        BedrockFormService.showButtons(admin, "GIVE ITEM · " + targetName,
                "Choose an item, then choose the quantity.",
                items, index -> {
                    if (allowed(admin) && index >= 0 && index < items.size()) chooseAmount(admin, targetId, items.get(index));
                });
    }

    private static void chooseAmount(ServerPlayer admin, java.util.UUID targetId, String itemName) {
        List<String> amounts = List.of("1", "16", "64");
        BedrockFormService.showButtons(admin, "QUANTITY · " + itemName,
                "Choose the amount to grant.", List.of("1 ITEM", "16 ITEMS", "64 ITEMS"), index -> {
                    if (allowed(admin) && index >= 0 && index < amounts.size()) {
                        give(admin, targetId, itemName, Integer.parseInt(amounts.get(index)));
                    }
                });
    }

    public static int give(ServerPlayer admin, String targetName, String itemName) {
        String normalizedItem = itemName == null ? "" : itemName.toLowerCase(java.util.Locale.ROOT);
        Item item = ITEMS.get(normalizedItem);
        return give(admin, targetName, normalizedItem, item == Items.GOLDEN_APPLE ? 4 : 16);
    }

    public static int give(ServerPlayer admin, String targetName, String itemName, int amount) {
        if (!allowed(admin)) return denied(admin);
        String normalizedItem = itemName == null ? "" : itemName.toLowerCase(java.util.Locale.ROOT);
        Item item = ITEMS.get(normalizedItem);
        ServerPlayer target = admin.level().getServer().getPlayerList().getPlayerByName(targetName);
        return grantTo(admin, target, normalizedItem, item, amount);
    }

    private static int give(ServerPlayer admin, java.util.UUID targetId, String itemName, int amount) {
        if (!allowed(admin)) return denied(admin);
        String normalizedItem = itemName == null ? "" : itemName.toLowerCase(java.util.Locale.ROOT);
        Item item = ITEMS.get(normalizedItem);
        ServerPlayer target = admin.level().getServer().getPlayerList().getPlayer(targetId);
        return grantTo(admin, target, normalizedItem, item, amount);
    }

    private static int grantTo(ServerPlayer admin, ServerPlayer target, String itemName, Item item, int amount) {
        if (item == null || target == null || amount < 1 || amount > 2304) {
            admin.sendSystemMessage(Component.literal("§cUnknown item/player or invalid amount (1–2304)."));
            return 0;
        }
        grant(target, item, amount);
        ForgeSoloFabric.LOGGER.info("Admin grant: operator={} operatorUuid={} target={} targetUuid={} item={} amount={}",
                admin.getName().getString(), admin.getUUID(), target.getName().getString(), target.getUUID(), itemName, amount);
        admin.sendSystemMessage(Component.literal("§aGranted " + amount + " " + itemName + " to " + target.getName().getString() + "."));
        target.sendSystemMessage(Component.literal("§aAn administrator granted you " + amount + " " + itemName + "."));
        return 1;
    }

    private static void confirmFreebie(ServerPlayer admin) {
        BedrockFormService.showButtons(admin, "CONFIRM SERVER FREEBIE",
                "This gives every online player 16 bread, 8 iron ingots and 2 golden apples.",
                List.of("CONFIRM FREEBIE", "CANCEL"), index -> {
                    if (index == 0 && allowed(admin)) freebie(admin);
                    else open(admin);
                });
    }

    public static int requestFreebie(ServerPlayer admin) {
        if (!allowed(admin)) return denied(admin);
        admin.sendSystemMessage(Component.literal("§c[ CONFIRM SERVER FREEBIE ]")
                .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/fern admin freebie confirm"))));
        admin.sendSystemMessage(Component.literal("§7This grants all online players 16 bread, 8 iron and 2 golden apples."));
        return 1;
    }

    public static int freebie(ServerPlayer admin) {
        if (!allowed(admin)) return denied(admin);
        var players = admin.level().getServer().getPlayerList().getPlayers();
        for (ServerPlayer target : players) {
            grant(target, Items.BREAD, 16);
            grant(target, Items.IRON_INGOT, 8);
            grant(target, Items.GOLDEN_APPLE, 2);
            target.sendSystemMessage(Component.literal("§aFern server freebie: 16 bread, 8 iron and 2 golden apples."));
        }
        ForgeSoloFabric.LOGGER.info("Admin freebie: operator={} operatorUuid={} recipients={} recipientUuids={}",
                admin.getName().getString(), admin.getUUID(), players.size(),
                players.stream().map(player -> player.getUUID().toString()).toList());
        admin.sendSystemMessage(Component.literal("§aFreebie sent to " + players.size() + " online players."));
        return 1;
    }

    private static void grant(ServerPlayer target, Item item, int amount) {
        ItemStack stack = new ItemStack(item, amount);
        if (!target.getInventory().add(stack)) target.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
    }

    private static int denied(ServerPlayer player) {
        if (player != null) player.sendSystemMessage(Component.literal("§cOperator permission required."));
        return 0;
    }
}
