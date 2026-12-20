package com.forgemagic.fabric;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/** Persistent daily quest board with 100 rotating combat quests and upgrade-point rewards. */
public final class FernQuestBoardService {
    private static final String NPC_TAG = "fern_quest_board_npc";
    private static final String[] MOB_IDS = {
            "zombie", "skeleton", "spider", "creeper", "husk", "stray", "witch", "slime", "drowned", "phantom",
            "enderman", "blaze", "magma_cube", "piglin", "pillager", "vindicator", "guardian", "shulker", "ravager", "wither_skeleton"
    };
    private static final List<QuestDefinition> QUESTS = IntStream.range(0, 100)
            .mapToObj(index -> {
                int tier = index / MOB_IDS.length;
                String mob = MOB_IDS[index % MOB_IDS.length];
                int required = 3 + index * 2;
                int points = 1 + index / 25;
                int emeralds = 8 + index * 2;
                String difficulty = tier == 0 ? "Initiate" : tier == 1 ? "Veteran" : tier == 2 ? "Elite" : tier == 3 ? "Mythic" : "Legendary";
                return new QuestDefinition("fern_quest_" + String.format(java.util.Locale.ROOT, "%03d", index + 1),
                        difficulty + " " + mob.replace('_', ' ') + " hunt", mob, required, points, emeralds);
            }).toList();

    private final ConcurrentHashMap<UUID, Progress> progress = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Progress> escherProgress = new ConcurrentHashMap<>();
    private static final String ESCHER_QUEST_ID = "daily_escher_delver";
    private static final int ESCHER_REQUIRED = 10;
    private static final int ESCHER_REWARD_EMERALDS = 16;
    private final Path file = Path.of("config", "forge-quests.properties");
    private final PlayerProgressionModifiers progression;

    public FernQuestBoardService() { this(null); }
    public FernQuestBoardService(PlayerProgressionModifiers progression) { this.progression = progression; load(); }

    public static int questCount() { return QUESTS.size(); }

    public void spawnNpc(ServerPlayer admin) {
        @SuppressWarnings("unchecked") EntityType<? extends Villager> type = (EntityType<? extends Villager>) BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse("minecraft:villager"));
        Villager npc = new Villager(type, admin.level());
        npc.setPos(admin.getX(), admin.getY(), admin.getZ()); npc.setYRot(admin.getYRot());
        npc.setCustomName(Component.literal("§b§lFern Questkeeper")); npc.setCustomNameVisible(true);
        npc.setNoAi(true); npc.setPersistenceRequired(); npc.addTag(NPC_TAG); admin.level().addFreshEntity(npc);
        admin.sendSystemMessage(Component.literal("§aQuestkeeper spawned. Players can right-click it or use §f/quests§a."));
    }

    public boolean isQuestNpc(net.minecraft.world.entity.Entity entity) { return entity.entityTags().contains(NPC_TAG); }

    public void onMobKill(ServerPlayer player, LivingEntity killed) {
        if (killed instanceof ServerPlayer) return;
        UUID playerId = player.getUUID();
        boolean changed = false;
        QuestDefinition quest = questFor(playerId);
        Identifier killedId = BuiltInRegistries.ENTITY_TYPE.getKey(killed.getType());
        Progress current = current(playerId);
        if (!current.claimed() && quest.mobId().equals(killedId.getPath()) && current.completed() < quest.required()) {
            progress.put(playerId, new Progress(current.day(), current.questId(), current.completed() + 1, false));
            changed = true;
        }
        if ("tid".equals(killed.level().dimension().identifier().getNamespace())
                && killed.getType().getCategory() == MobCategory.MONSTER) {
            Progress dungeon = currentEscher(playerId);
            if (!dungeon.claimed() && dungeon.completed() < ESCHER_REQUIRED) {
                escherProgress.put(playerId, new Progress(
                        dungeon.day(), ESCHER_QUEST_ID, dungeon.completed() + 1, false));
                changed = true;
            }
        }
        if (changed) save();
    }

    public void show(ServerPlayer player) {
        QuestDefinition quest = questFor(player.getUUID());
        Progress state = current(player.getUUID());
        player.sendSystemMessage(Component.literal("§b§lFERN QUEST BOARD §8— §7" + QUESTS.size() + " rotating quests"));
        player.sendSystemMessage(Component.literal("§3" + quest.label() + " §8| §fDefeat " + quest.required() + " " + quest.mobId().replace('_', ' ') + "s"));
        player.sendSystemMessage(Component.literal("§7Progress: §f" + Math.min(quest.required(), state.completed()) + "/" + quest.required()
                + " §8| §eReward: " + quest.emeralds() + " emeralds §8+ §d" + quest.upgradePoints() + " upgrade point(s)"));
        if (state.claimed()) {
            player.sendSystemMessage(Component.literal("§aReward claimed today. The quest rotates at 00:00 UTC."));
        } else if (state.completed() >= quest.required()) {
            player.sendSystemMessage(Component.literal("§a[ CLAIM REWARD ]")
                    .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/quests claim " + quest.id()))));
        } else {
            player.sendSystemMessage(Component.literal("§7Keep going. Use §f/quests§7 to check progress anytime."));
        }

        Progress dungeon = currentEscher(player.getUUID());
        player.sendSystemMessage(Component.literal("§5§lESCHER DELVER §8— §fDefeat " + ESCHER_REQUIRED
                + " dungeon monsters §8| §eReward: " + ESCHER_REWARD_EMERALDS + " emeralds"));
        player.sendSystemMessage(Component.literal("§7Progress: §f" + Math.min(ESCHER_REQUIRED, dungeon.completed())
                + "/" + ESCHER_REQUIRED + " §8| §7Only monster kills inside a §f tid: §7dimension count."));
        if (dungeon.claimed()) {
            player.sendSystemMessage(Component.literal("§aEscher Delver reward claimed today."));
        } else if (dungeon.completed() >= ESCHER_REQUIRED) {
            player.sendSystemMessage(Component.literal("§a[ CLAIM 16 EMERALDS ]")
                    .withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand("/quests claim " + ESCHER_QUEST_ID))));
        }
    }

    public boolean claim(ServerPlayer player, String questId) {
        if (ESCHER_QUEST_ID.equals(questId)) return claimEscher(player);
        QuestDefinition quest = questFor(player.getUUID());
        if (!quest.id().equals(questId)) {
            player.sendSystemMessage(Component.literal("§cThat quest is not your currently assigned quest."));
            return false;
        }
        Progress state = current(player.getUUID());
        if (state.claimed() || state.completed() < quest.required()) {
            player.sendSystemMessage(Component.literal("§cQuest is incomplete or already claimed."));
            return false;
        }
        Progress claimed = new Progress(state.day(), state.questId(), state.completed(), true);
        progress.put(player.getUUID(), claimed);
        if (!persist()) {
            progress.put(player.getUUID(), state);
            player.sendSystemMessage(Component.literal("§cQuest reward was not delivered because progress could not be saved."));
            return false;
        }
        if (progression != null) progression.awardUpgradePoints(player.getUUID(), quest.upgradePoints());
        ItemStack reward = new ItemStack(Items.EMERALD, quest.emeralds());
        FernItemBindingService.bind(reward, player.getUUID(), false);
        if (!player.getInventory().add(reward)) player.drop(reward, false, net.minecraft.util.Prediction.SERVER_ONLY);
        player.sendSystemMessage(Component.literal("§aQuest complete: §f" + quest.label() + " §a— received §f" + quest.emeralds()
                + " emeralds §aand §d" + quest.upgradePoints() + " upgrade point(s)§a."));
        return true;
    }

    private boolean claimEscher(ServerPlayer player) {
        UUID playerId = player.getUUID();
        Progress state = currentEscher(playerId);
        if (state.claimed() || state.completed() < ESCHER_REQUIRED) {
            player.sendSystemMessage(Component.literal("§cEscher Delver is incomplete or already claimed today."));
            return false;
        }
        Progress claimed = new Progress(state.day(), ESCHER_QUEST_ID, state.completed(), true);
        escherProgress.put(playerId, claimed);
        if (!persist()) {
            escherProgress.put(playerId, state);
            player.sendSystemMessage(Component.literal("§cEscher Delver reward was not delivered because progress could not be saved."));
            return false;
        }
        ItemStack reward = new ItemStack(Items.EMERALD, ESCHER_REWARD_EMERALDS);
        FernItemBindingService.bind(reward, playerId, false);
        if (!player.getInventory().add(reward)) player.drop(reward, false, net.minecraft.util.Prediction.SERVER_ONLY);
        player.sendSystemMessage(Component.literal("§aEscher Delver complete — received §f"
                + ESCHER_REWARD_EMERALDS + " emeralds§a."));
        return true;
    }

    private QuestDefinition questFor(UUID id) {
        long day = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        return QUESTS.get((int) Math.floorMod(day, QUESTS.size()));
    }

    public void save() { persist(); }

    private boolean persist() {
        try {
            Files.createDirectories(file.getParent());
            Properties properties = new Properties();
            progress.forEach((uuid, value) -> properties.setProperty(uuid.toString(),
                    value.day() + "," + value.questId() + "," + value.completed() + "," + value.claimed()));
            escherProgress.forEach((uuid, value) -> properties.setProperty("escher." + uuid,
                    value.day() + "," + ESCHER_QUEST_ID + "," + value.completed() + "," + value.claimed()));
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) {
                properties.store(out, "Fern rotating quest progress");
            }
            try {
                Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Exception error) {
            ForgeSoloFabric.LOGGER.warn("Could not save Fern quest progress", error);
            return false;
        }
    }

    private Progress current(UUID id) {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        QuestDefinition quest = questFor(id);
        return progress.compute(id, (key, old) -> old == null || !old.day().equals(today) || !old.questId().equals(quest.id())
                ? new Progress(today, quest.id(), 0, false) : old);
    }

    private Progress currentEscher(UUID id) {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        return escherProgress.compute(id, (key, old) ->
                old == null || !old.day().equals(today) || !old.questId().equals(ESCHER_QUEST_ID)
                        ? new Progress(today, ESCHER_QUEST_ID, 0, false) : old);
    }

    private void load() {
        if (!Files.exists(file)) return;
        try (InputStream in = Files.newInputStream(file)) {
            Properties p = new Properties(); p.load(in);
            for (String key : p.stringPropertyNames()) {
                try {
                    boolean escher = key.startsWith("escher.");
                    UUID id = UUID.fromString(escher ? key.substring("escher.".length()) : key);
                    String[] parts = p.getProperty(key, "").split(",");
                    if (escher) {
                        if (parts.length == 4) {
                            escherProgress.put(id, new Progress(parts[0], ESCHER_QUEST_ID,
                                    Math.max(0, Integer.parseInt(parts[2])), Boolean.parseBoolean(parts[3])));
                        } else if (parts.length == 3) {
                            escherProgress.put(id, new Progress(parts[0], ESCHER_QUEST_ID,
                                    Math.max(0, Integer.parseInt(parts[1])), Boolean.parseBoolean(parts[2])));
                        }
                    } else if (parts.length == 4) {
                        progress.put(id, new Progress(parts[0], parts[1],
                                Math.max(0, Integer.parseInt(parts[2])), Boolean.parseBoolean(parts[3])));
                    } else if (parts.length == 3) {
                        progress.put(id, new Progress(parts[0], "",
                                Math.max(0, Integer.parseInt(parts[1])), Boolean.parseBoolean(parts[2])));
                    }
                } catch (RuntimeException ignored) { }
            }
        } catch (Exception error) { ForgeSoloFabric.LOGGER.warn("Could not load Fern quest progress", error); }
    }

    private record QuestDefinition(String id, String label, String mobId, int required, int upgradePoints, int emeralds) { }
    private record Progress(String day, String questId, int completed, boolean claimed) { }
}
