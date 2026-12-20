package com.forgemagic.fabric;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Public server-side access points for Fern's dedicated arenas and Escher entry. */
public final class FernWaypointService {
    public static final int MAX_PUBLIC_WAYPOINTS = 66;
    private static final String DUNGEON_PREPARE_FUNCTION = "function tid:general/prepare_layer_1_entry";
    private final Map<String, Waypoint> waypoints = new LinkedHashMap<>();

    public FernWaypointService() {
        generate("class", "Class Change", "forge_class_arena", 65, -32, 32, 50, 120);
        waypoints.put("dungeon-001", new Waypoint(
                "dungeon-001", "Escher Dungeon Entrance", "tid:layer_1", 0, 55, 0));
    }

    public void list(ServerPlayer player, String filter) {
        String normalized = filter == null ? "" : filter.toLowerCase(Locale.ROOT);
        player.sendSystemMessage(Component.literal("§dFern Waypoints §8— §f" + waypoints.size() + " public access points"));
        int shown = 0;
        for (Waypoint waypoint : waypoints.values()) {
            if (!normalized.isEmpty() && !waypoint.id().startsWith(normalized)) continue;
            player.sendSystemMessage(Component.literal("§e" + waypoint.id() + " §7— §f" + waypoint.label() + " §8(" + waypoint.worldId() + ")"));
            if (++shown >= 40) {
                player.sendSystemMessage(Component.literal("§7Showing 40 results. Filter with §f/waypoints class§7 or §f/waypoints dungeon§7."));
                break;
            }
        }
    }

    public boolean teleport(ServerPlayer player, String requested) {
        String id = alias(requested);
        Waypoint waypoint = waypoints.get(id);
        if (waypoint == null) {
            player.sendSystemMessage(Component.literal("§cUnknown waypoint. Try §f/waypoints§c."));
            return false;
        }
        MinecraftServer server = player.level().getServer();
        if (server == null) return false;
        ServerLevel target = findLevel(server, waypoint.worldId());
        if (target == null) {
            player.sendSystemMessage(Component.literal("§cThe destination world §f" + waypoint.worldId() + "§c is not loaded. Create or import it before using this waypoint."));
            return false;
        }
        if (waypoint.id().equals("dungeon-001")) {
            return teleportToDungeonEntry(player, server, target);
        }
        boolean moved = player.teleportTo(target, waypoint.x() + 0.5, waypoint.y(), waypoint.z() + 0.5,
                java.util.Set.of(), player.getYRot(), player.getXRot(), false);
        if (!moved) {
            player.sendSystemMessage(Component.literal("§cTeleport was rejected by the server for §f" + waypoint.id() + "§c."));
            return false;
        }
        player.sendSystemMessage(Component.literal("§aTeleported to §f" + waypoint.label() + " §7(" + waypoint.id() + ")§a."));
        return true;
    }

    private boolean teleportToDungeonEntry(ServerPlayer player, MinecraftServer server, ServerLevel target) {
        try {
            server.getCommands().getDispatcher().execute(
                    DUNGEON_PREPARE_FUNCTION, server.createCommandSourceStack());
        } catch (CommandSyntaxException error) {
            player.sendSystemMessage(Component.literal(
                    "§cEscher's entry-preparation function is unavailable. The dungeon datapack may be missing or inactive."));
            return false;
        }
        BlockPos safe = findSafeLanding(target);
        if (safe == null) {
            player.sendSystemMessage(Component.literal(
                    "§cEscher's landing chamber is not ready or has no safe floor. No teleport was performed."));
            return false;
        }
        boolean moved = player.teleportTo(target, safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5,
                java.util.Set.of(), player.getYRot(), player.getXRot(), false);
        if (!moved) {
            player.sendSystemMessage(Component.literal("§cThe server rejected the Escher dungeon teleport."));
            return false;
        }
        player.sendSystemMessage(Component.literal("§aEntered the §fEscher Dungeon§a. Use §f/fern return§a to leave."));
        return true;
    }

    /**
     * The datapack prepares the chamber around (0, 55, 0). Never guess a spawn:
     * require a loaded chunk, a sturdy non-fluid floor, and two clear body blocks.
     */
    private BlockPos findSafeLanding(ServerLevel level) {
        int[] verticalOffsets = {0, 1, -1, 2, -2};
        for (int radius = 0; radius <= 6; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy : verticalOffsets) {
                        BlockPos feet = new BlockPos(dx, 55 + dy, dz);
                        BlockPos floor = feet.below();
                        BlockPos head = feet.above();
                        if (!level.hasChunkAt(floor) || !level.hasChunkAt(head)) continue;

                        var floorState = level.getBlockState(floor);
                        if (!floorState.isFaceSturdy(level, floor, Direction.UP)
                                || !floorState.getFluidState().isEmpty()) continue;
                        var feetState = level.getBlockState(feet);
                        var headState = level.getBlockState(head);
                        if (!feetState.getCollisionShape(level, feet).isEmpty()
                                || !headState.getCollisionShape(level, head).isEmpty()
                                || !feetState.getFluidState().isEmpty()
                                || !headState.getFluidState().isEmpty()) continue;
                        return feet;
                    }
                }
            }
        }
        return null;
    }

    private String alias(String requested) {
        String value = requested == null ? "" : requested.toLowerCase(Locale.ROOT);
        if (value.equals("class")) return "class-001";
        if (value.equals("dungeon") || value.equals("escher")) return "dungeon-001";
        return value;
    }

    public boolean isWorldLoaded(MinecraftServer server, String worldId) {
        return server != null && findLevel(server, worldId) != null;
    }

    private ServerLevel findLevel(MinecraftServer server, String worldId) {
        for (ServerLevel level : server.getAllLevels()) {
            String location = level.dimension().identifier().toString();
            String path = level.dimension().identifier().getPath();
            if (location.equals(worldId) || location.endsWith(":" + worldId) || path.equals(worldId)) return level;
        }
        return null;
    }

    public int size() { return waypoints.size(); }

    private void generate(String prefix, String label, String worldId, int count, int min, int max, int minY, int maxY) {
        int columns = (int) Math.ceil(Math.sqrt(count));
        int span = Math.max(1, max - min);
        for (int index = 0; index < count; index++) {
            int row = index / columns;
            int column = index % columns;
            int x = min + (int) Math.round((double) column * span / Math.max(1, columns - 1));
            int z = min + (int) Math.round((double) row * span / Math.max(1, (count + columns - 1) / columns - 1));
            int y = Math.min(maxY - 1, Math.max(minY + 1, minY + 30));
            String id = String.format(Locale.ROOT, "%s-%03d", prefix, index + 1);
            waypoints.put(id, new Waypoint(id, label + " Waypoint " + (index + 1), worldId, x, y, z));
        }
    }

    public record Waypoint(String id, String label, String worldId, int x, int y, int z) { }
}
