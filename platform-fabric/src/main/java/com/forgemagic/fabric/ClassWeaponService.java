package com.forgemagic.fabric;

import com.forgemagic.api.ClassId;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * Issues and validates the one designated panel key for each permanent class.
 * The marker and class identity are stored in server-side item custom data;
 * vanilla tools with the same base item are never accepted.
 */
public final class ClassWeaponService {
    private static final String MARKER = "forge_solo_class_weapon";
    private static final String CLASS = "forge_solo_weapon_class";

    private ClassWeaponService() { }

    public static boolean grant(ServerPlayer player, ClassId playerClass) {
        if (playerClass == null || playerClass == ClassId.NOVICE) {
            player.sendSystemMessage(Component.literal("§cChoose a permanent class before receiving a class weapon."));
            return false;
        }

        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            if (isMatching(player.getInventory().getItem(slot), playerClass, player.getUUID())) {
                player.sendSystemMessage(Component.literal("§7You already have your " + displayName(playerClass) + "."));
                return true;
            }
        }

        ItemStack weapon = new ItemStack(baseItem(playerClass));
        weapon.set(DataComponents.CUSTOM_NAME, Component.literal(displayName(playerClass)).withStyle(ChatFormatting.GOLD));
        CustomData.update(DataComponents.CUSTOM_DATA, weapon, tag -> {
            tag.putString(MARKER, "true");
            tag.putString(CLASS, playerClass.name());
        });
        FernItemBindingService.bind(weapon, player.getUUID(), false);

        if (!player.getInventory().add(weapon)) {
            player.drop(weapon, false, net.minecraft.util.Prediction.SERVER_ONLY);
            player.sendSystemMessage(Component.literal("§eYour inventory was full, so your class weapon was dropped beside you."));
        } else {
            player.sendSystemMessage(Component.literal("§aClass weapon received: §f" + displayName(playerClass) + "§a."));
        }
        return true;
    }

    public static boolean isMatching(ItemStack stack, ClassId playerClass, java.util.UUID playerId) {
        if (stack == null || stack.isEmpty() || playerClass == null || playerClass == ClassId.NOVICE
                || playerId == null || stack.getItem() != baseItem(playerClass)
                || !playerId.equals(FernItemBindingService.owner(stack))) return false;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        var tag = data.copyTag();
        return tag.getStringOr(MARKER, "").equals("true")
                && tag.getStringOr(CLASS, "").equals(playerClass.name());
    }

    private static Item baseItem(ClassId playerClass) {
        return switch (playerClass) {
            case LUMBER -> Items.IRON_AXE;
            case MINER -> Items.IRON_PICKAXE;
            case CRAFTSMAN -> Items.MACE;
            case MARKSMAN -> Items.BOW;
            case HEALER -> Items.BOOK;
            case NOVICE -> Items.AIR;
        };
    }

    private static String displayName(ClassId playerClass) {
        return switch (playerClass) {
            case LUMBER -> "Lumber Axe";
            case MINER -> "Miner Pickaxe";
            case CRAFTSMAN -> "Craftsman Hammer";
            case MARKSMAN -> "Marksman Bow";
            case HEALER -> "Healer Book";
            case NOVICE -> "Class Weapon";
        };
    }
}
