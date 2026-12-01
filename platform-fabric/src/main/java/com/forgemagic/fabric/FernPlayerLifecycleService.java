package com.forgemagic.fabric;

import com.forgemagic.mobs.AfkKickPolicy;
import com.forgemagic.skills.ArcanaCatalog;
import com.forgemagic.skills.GachaService;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/** Persistent player lifecycle state for gacha, Arcana unlocks, and AFK enforcement. */
public final class FernPlayerLifecycleService {
    private final Path path = Path.of("config", "forge-player-lifecycle.properties");
    private final Map<UUID, GachaService.PlayerState> gacha = new HashMap<>();
    private final Map<UUID, Set<String>> arcana = new HashMap<>();
    private final Map<UUID, Integer> pendingSubworldEntitlements = new HashMap<>();
    private final Map<UUID, Position> positions = new HashMap<>();
    private final AfkKickPolicy afk = new AfkKickPolicy();

    public FernPlayerLifecycleService() { load(); }

    public synchronized GachaService.Grant onJoin(ServerPlayer player) {
        UUID id = player.getUUID();
        afk.join(id, System.currentTimeMillis());
        GachaService.Grant grant = GachaService.grantFirstJoin(gacha.getOrDefault(id, GachaService.PlayerState.fresh()));
        gacha.put(id, grant.state());
        save();
        return grant;
    }

    /** Call once per second for connected players. */
    public synchronized GachaService.Grant recordConnectedSecond(ServerPlayer player) {
        UUID id = player.getUUID();
        Position previous = positions.put(id, new Position(player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
        if (previous == null || previous.changed(player)) afk.activity(id, System.currentTimeMillis());
        GachaService.PlayerState state = gacha.getOrDefault(id, GachaService.PlayerState.fresh());
        GachaService.Grant grant = GachaService.recordConnectedPlaytime(state, 1_000L);
        gacha.put(id, grant.state());
        if (grant.rollsGranted() > 0 || state.connectedMillis() / 60_000L != grant.state().connectedMillis() / 60_000L) save();
        return grant;
    }

    public synchronized void markActivity(ServerPlayer player) {
        afk.activity(player.getUUID(), System.currentTimeMillis());
    }

    public synchronized AfkKickPolicy.Decision afkDecision(ServerPlayer player) {
        return afk.observe(player.getUUID(), System.currentTimeMillis());
    }

    public synchronized void onDisconnect(UUID id) {
        positions.remove(id);
        afk.leave(id);
        save();
    }

    public synchronized GachaService.PlayerState state(UUID id) {
        return gacha.getOrDefault(id, GachaService.PlayerState.fresh());
    }

    public synchronized GachaService.Roll roll(UUID id) {
        GachaService.PlayerState state = state(id);
        GachaService.Roll roll = GachaService.roll(ThreadLocalRandom.current(), state);
        GachaService.PlayerState consumed = GachaService.consumeRoll(state);
        if (roll.outcome() == GachaService.Outcome.ONE_REROLL) {
            consumed = new GachaService.PlayerState(consumed.firstJoinRollsGranted(), consumed.hourRollGranted(),
                    consumed.connectedMillis(), consumed.rollsAvailable() + 1);
        }
        gacha.put(id, consumed);
        if (roll.arcanaTalent() != null) arcana.computeIfAbsent(id, ignored -> new HashSet<>()).add(roll.arcanaTalent().id());
        if (roll.outcome() == GachaService.Outcome.PERSONAL_SUBWORLD) {
            pendingSubworldEntitlements.merge(id, 1, Integer::sum);
        }
        save();
        return roll;
    }

    /** Performs and persists a ten-draw bundle as one synchronized state transition. */
    public synchronized List<GachaService.Roll> tenDraw(UUID id) {
        GachaService.PlayerState state = state(id);
        GachaService.TenDraw bundle = GachaService.tenDraw(ThreadLocalRandom.current(), state);
        gacha.put(id, bundle.state());
        for (GachaService.Roll roll : bundle.rolls()) {
            if (roll.arcanaTalent() != null) arcana.computeIfAbsent(id, ignored -> new HashSet<>()).add(roll.arcanaTalent().id());
            if (roll.outcome() == GachaService.Outcome.PERSONAL_SUBWORLD) {
                pendingSubworldEntitlements.merge(id, 1, Integer::sum);
            }
        }
        save();
        return bundle.rolls();
    }

    public synchronized Set<String> arcana(UUID id) {
        return Set.copyOf(arcana.getOrDefault(id, Set.of()));
    }

    public synchronized boolean hasArcana(UUID id, String talentId) {
        return arcana.getOrDefault(id, Set.of()).contains(talentId);
    }

    public synchronized int pendingSubworldEntitlements(UUID id) {
        return pendingSubworldEntitlements.getOrDefault(id, 0);
    }

    private void save() {
        try {
            Files.createDirectories(path.getParent());
            Properties properties = new Properties();
            gacha.forEach((id, state) -> {
                String prefix = id + ".gacha.";
                properties.setProperty(prefix + "first", Boolean.toString(state.firstJoinRollsGranted()));
                properties.setProperty(prefix + "hour", Boolean.toString(state.hourRollGranted()));
                properties.setProperty(prefix + "millis", Long.toString(state.connectedMillis()));
                properties.setProperty(prefix + "rolls", Integer.toString(state.rollsAvailable()));
            });
            arcana.forEach((id, talents) -> properties.setProperty(id + ".arcana", String.join(",", talents)));
            pendingSubworldEntitlements.forEach((id, count) -> properties.setProperty(id + ".subworld_entitlements", Integer.toString(count)));
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            try (var out = Files.newOutputStream(temp)) { properties.store(out, "Fern player lifecycle state"); }
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception error) {
            ForgeSoloFabric.LOGGER.warn("Could not persist Fern player lifecycle state", error);
        }
    }

    private void load() {
        if (!Files.exists(path)) return;
        try (var in = Files.newInputStream(path)) {
            Properties properties = new Properties(); properties.load(in);
            Map<UUID, GachaParts> parts = new HashMap<>();
            for (String key : properties.stringPropertyNames()) {
                String[] pieces = key.split("\\.", 4);
                if (pieces.length < 2) continue;
                UUID id; try { id = UUID.fromString(pieces[0]); } catch (IllegalArgumentException ignored) { continue; }
                if (pieces.length == 3 && pieces[1].equals("gacha")) {
                    GachaParts part = parts.computeIfAbsent(id, ignored -> new GachaParts());
                    switch (pieces[2]) {
                        case "first" -> part.first = Boolean.parseBoolean(properties.getProperty(key));
                        case "hour" -> part.hour = Boolean.parseBoolean(properties.getProperty(key));
                        case "millis" -> part.millis = Math.max(0L, Long.parseLong(properties.getProperty(key)));
                        case "rolls" -> part.rolls = Math.max(0, Integer.parseInt(properties.getProperty(key)));
                        default -> { }
                    }
                } else if (pieces.length == 2 && pieces[1].equals("arcana")) {
                    Set<String> values = new HashSet<>();
                    for (String value : properties.getProperty(key, "").split(",")) if (ArcanaCatalog.byId(value) != null) values.add(value);
                    arcana.put(id, values);
                } else if (pieces.length == 2 && pieces[1].equals("subworld_entitlements")) {
                    pendingSubworldEntitlements.put(id, Math.max(0, Integer.parseInt(properties.getProperty(key))));
                }
            }
            parts.forEach((id, value) -> gacha.put(id, new GachaService.PlayerState(value.first, value.hour, value.millis, value.rolls)));
        } catch (Exception error) {
            ForgeSoloFabric.LOGGER.warn("Could not load Fern player lifecycle state", error);
        }
    }

    private static final class GachaParts {
        boolean first;
        boolean hour;
        long millis;
        int rolls;
    }

    private record Position(double x, double y, double z, float yaw, float pitch) {
        boolean changed(ServerPlayer player) {
            return Math.abs(x - player.getX()) > 0.01 || Math.abs(y - player.getY()) > 0.01
                    || Math.abs(z - player.getZ()) > 0.01 || Math.abs(yaw - player.getYRot()) > 1.0
                    || Math.abs(pitch - player.getXRot()) > 1.0;
        }
    }
}
