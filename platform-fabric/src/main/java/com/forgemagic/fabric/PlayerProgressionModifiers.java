package com.forgemagic.fabric;

import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Persistent vendor modifiers plus Fern class-skill upgrades. */
public final class PlayerProgressionModifiers {
    public enum UpgradeType { COOLDOWN, MANA, STRENGTH }

    private static final Identifier HEALTH_MODIFIER = Identifier.fromNamespaceAndPath(ForgeSoloFabric.MOD_ID, "vendor_health_multiplier");
    private static final double POINT_COOLDOWN = 0.005;
    private static final double POINT_MANA = 0.007;
    private static final double POINT_STRENGTH = 0.03;
    private final Map<UUID, Double> cooldownReduction = new ConcurrentHashMap<>();
    private final Map<UUID, Double> xpMultiplier = new ConcurrentHashMap<>();
    private final Map<UUID, Double> healthMultiplier = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> upgradePoints = new ConcurrentHashMap<>();
    private final Map<UUID, Double> skillCooldownReduction = new ConcurrentHashMap<>();
    private final Map<UUID, Double> manaUsageReduction = new ConcurrentHashMap<>();
    private final Map<UUID, Double> strengthEnhancement = new ConcurrentHashMap<>();

    public PlayerProgressionModifiers() { load(); }

    public void apply(ServerPlayer player, String offerId) {
        UUID id = player.getUUID();
        switch (offerId) {
            case "cooldown_scroll_small" -> cooldownReduction.merge(id, 0.05, (a, b) -> Math.min(0.30, a + b));
            case "cooldown_scroll_large" -> cooldownReduction.merge(id, 0.12, (a, b) -> Math.min(0.30, a + b));
            case "xp_multiplier_1_25" -> xpMultiplier.merge(id, 0.25, (a, b) -> Math.min(1.0, a + b));
            case "xp_multiplier_1_5" -> xpMultiplier.merge(id, 0.50, (a, b) -> Math.min(1.0, a + b));
            case "health_multiplier_1_25" -> { healthMultiplier.merge(id, 0.25, Math::max); setHealthMultiplier(player, healthMultiplier.get(id)); }
            case "health_multiplier_1_5" -> { healthMultiplier.merge(id, 0.50, Math::max); setHealthMultiplier(player, healthMultiplier.get(id)); }
            default -> { }
        }
        save();
    }

    public synchronized boolean awardUpgradePoints(UUID player, int amount) {
        if (player == null || amount <= 0) return false;
        upgradePoints.merge(player, Math.min(1000, amount), (a, b) -> Math.min(1000, a + b));
        save();
        return true;
    }

    public synchronized boolean spendUpgradePoint(UUID player, UpgradeType type) {
        if (player == null || type == null || upgradePoints.getOrDefault(player, 0) < 1) return false;
        upgradePoints.computeIfPresent(player, (id, points) -> points - 1);
        switch (type) {
            case COOLDOWN -> skillCooldownReduction.merge(player, POINT_COOLDOWN, (a, b) -> Math.min(0.75, a + b));
            case MANA -> manaUsageReduction.merge(player, POINT_MANA, (a, b) -> Math.min(0.80, a + b));
            case STRENGTH -> strengthEnhancement.merge(player, POINT_STRENGTH, (a, b) -> Math.min(3.0, a + b));
        }
        save();
        return true;
    }

    public int upgradePoints(UUID player) { return upgradePoints.getOrDefault(player, 0); }
    public double cooldownReduction(UUID player) { return Math.min(0.75, cooldownReduction.getOrDefault(player, 0.0) + skillCooldownReduction.getOrDefault(player, 0.0)); }
    public double manaUsageReduction(UUID player) { return manaUsageReduction.getOrDefault(player, 0.0); }
    public double strengthEnhancement(UUID player) { return strengthEnhancement.getOrDefault(player, 0.0); }
    public double xpMultiplier(UUID player) { return 1.0 + xpMultiplier.getOrDefault(player, 0.0); }
    public int scaledExperience(UUID player, int base) { return (int) Math.max(0, Math.round(base * xpMultiplier(player))); }

    public void restore(ServerPlayer player) {
        double health = healthMultiplier.getOrDefault(player.getUUID(), 0.0);
        if (health > 0) setHealthMultiplier(player, health);
    }

    private void setHealthMultiplier(ServerPlayer player, double amount) {
        var attribute = player.getAttribute(Attributes.MAX_HEALTH);
        if (attribute == null) return;
        attribute.removeModifier(HEALTH_MODIFIER);
        attribute.addOrUpdateTransientModifier(new AttributeModifier(HEALTH_MODIFIER, Math.min(0.50, Math.max(0.0, amount)), AttributeModifier.Operation.ADD_MULTIPLIED_BASE));
        player.setHealth(Math.min(player.getHealth(), player.getMaxHealth()));
    }

    private void save() {
        try {
            Files.createDirectories(Path.of("config"));
            Properties p = new Properties();
            cooldownReduction.forEach((id, value) -> p.setProperty(id + ".cooldown", Double.toString(value)));
            xpMultiplier.forEach((id, value) -> p.setProperty(id + ".xp", Double.toString(value)));
            healthMultiplier.forEach((id, value) -> p.setProperty(id + ".health", Double.toString(value)));
            upgradePoints.forEach((id, value) -> p.setProperty(id + ".upgrade_points", Integer.toString(value)));
            skillCooldownReduction.forEach((id, value) -> p.setProperty(id + ".skill_cooldown", Double.toString(value)));
            manaUsageReduction.forEach((id, value) -> p.setProperty(id + ".mana_reduction", Double.toString(value)));
            strengthEnhancement.forEach((id, value) -> p.setProperty(id + ".strength", Double.toString(value)));
            try (var out = Files.newOutputStream(Path.of("config", "forge-player-modifiers.properties"))) {
                p.store(out, "Forge player modifiers and Fern skill upgrades");
            }
        } catch (Exception error) { ForgeSoloFabric.LOGGER.warn("Could not persist player modifiers", error); }
    }

    private void load() {
        Path path = Path.of("config", "forge-player-modifiers.properties");
        if (!Files.exists(path)) return;
        try (var in = Files.newInputStream(path)) {
            Properties p = new Properties(); p.load(in);
            for (String key : p.stringPropertyNames()) {
                String[] parts = key.split("\\."); if (parts.length != 2) continue;
                UUID id; try { id = UUID.fromString(parts[0]); } catch (IllegalArgumentException ignored) { continue; }
                try {
                    switch (parts[1]) {
                        case "cooldown" -> cooldownReduction.put(id, Double.parseDouble(p.getProperty(key)));
                        case "xp" -> xpMultiplier.put(id, Double.parseDouble(p.getProperty(key)));
                        case "health" -> healthMultiplier.put(id, Double.parseDouble(p.getProperty(key)));
                        case "upgrade_points" -> upgradePoints.put(id, Math.max(0, Integer.parseInt(p.getProperty(key))));
                        case "skill_cooldown" -> skillCooldownReduction.put(id, Math.max(0.0, Double.parseDouble(p.getProperty(key))));
                        case "mana_reduction" -> manaUsageReduction.put(id, Math.max(0.0, Double.parseDouble(p.getProperty(key))));
                        case "strength" -> strengthEnhancement.put(id, Math.max(0.0, Double.parseDouble(p.getProperty(key))));
                        default -> { }
                    }
                } catch (RuntimeException ignored) { }
            }
        } catch (Exception error) { ForgeSoloFabric.LOGGER.warn("Could not load player modifiers", error); }
    }
}
