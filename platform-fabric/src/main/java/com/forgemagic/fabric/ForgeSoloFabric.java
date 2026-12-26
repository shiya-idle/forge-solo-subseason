package com.forgemagic.fabric;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.forgemagic.api.ClassId;
import com.forgemagic.api.ManaState;
import com.forgemagic.api.SkillDefinition;
import com.forgemagic.claims.ImmutableClaimsService;
import com.forgemagic.claims.ThreeFactorConfirmation;
import com.forgemagic.skills.ContentCatalog;
import com.forgemagic.skills.ArcanaCatalog;
import com.forgemagic.skills.GachaService;
import com.forgemagic.skills.SkillRuntime;
import com.forgemagic.skills.WeeklyPlaytimeService;
import com.forgemagic.mobs.AfkKickPolicy;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

public final class ForgeSoloFabric implements ModInitializer {
    public static final String MOD_ID = "forge_solo_subseason";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    /** Shared server-side permission check for operator UI actions. */
    public static boolean isAdmin(ServerPlayer player) {
        if (player == null || player.level().getServer() == null) return false;
        return player.level().getServer().getPlayerList().isOp(player.nameAndId())
                || (adminPolicy != null && adminPolicy.isOperator(player));
    }
    private final SkillRuntime skillRuntime = new SkillRuntime(Clock.systemUTC());
    private final Map<UUID, PlayerSettings> settings = new ConcurrentHashMap<>();
    private final Map<UUID, Map<Integer, String>> bindings = new ConcurrentHashMap<>();
    private final Map<UUID, PendingClaim> pendingClaims = new ConcurrentHashMap<>();
    private FabricSkillConfig config;
    private FabricSkillEffects effects;
    private PvpTargetingEngine targeting;
    private ImmutableClaimsService claims;
    private ClaimPersistence claimStorage;
    private boolean claimStorageReady;
    private final PlayerProgressionModifiers progression = new PlayerProgressionModifiers();
    private final ForgeVendorService vendor = new ForgeVendorService(progression);
    private final CraftsmanWorkbench craftsman = new CraftsmanWorkbench(skillRuntime);
    private final FernEliteMobService eliteMobs = new FernEliteMobService();
    private final FernQuestBoardService questBoard = new FernQuestBoardService(progression);
    private final FernWaypointService waypoints = new FernWaypointService();
    private final ThirstService thirst = new ThirstService();
    private final FernMusicService music = new FernMusicService();
    private final FernPlayerLifecycleService lifecycle = new FernPlayerLifecycleService();
    private static FernAdminPolicy adminPolicy;
    private final PlayerClassService playerClasses = new PlayerClassService();
    private final Map<UUID, Long> classArenaMissingNoticeAt = new ConcurrentHashMap<>();
    private final Map<UUID, QualityProfile> quality = new ConcurrentHashMap<>();
    private final Map<UUID, ReturnPoint> lastMainWorldPlaces = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> mainWorldState = new ConcurrentHashMap<>();
    private static final Path MAIN_WORLD_RETURN_FILE = Path.of("config", "forge-main-world-returns.properties");
    private final Map<UUID, Long> companionSprintUntil = new ConcurrentHashMap<>();
    private final Map<UUID, Long> companionCrouchUntil = new ConcurrentHashMap<>();
    private ExtremeNightmareService difficulty;
    private CompanionHttpBridge companionBridge;

    @Override
    public void onInitialize() {
        ForgeSoloPayloads.registerCommon();
        ForgeSoloSounds.register();
        config = FabricSkillConfig.load();
        adminPolicy = FernAdminPolicy.load();
        loadLastMainWorldPlaces();
        FernWorldEditGuard.configure(adminPolicy);
        difficulty = new ExtremeNightmareService(loadNightmareMode());
        claims = new ImmutableClaimsService(config.purgeEffectsOnModBuildings());
        claimStorage = new ClaimPersistence(Path.of("config", "forge-claims.yml"));
        int loadedClaims = claimStorage.loadInto(claims);
        claimStorageReady = loadedClaims >= 0;
        if (!claimStorageReady) LOGGER.error("Claims are fail-closed: persistent storage is unavailable; claim creation is disabled.");
        BuildingCodeCatalog.loadInto(claims);
        new FabricClaimsGuard(claims).register();
        targeting = new PvpTargetingEngine(config);
        effects = new FabricSkillEffects(skillRuntime, config, claims, targeting, progression);
        ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) FernItemBindingService.bindInventory(player);
            return true;
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer player) FernItemBindingService.protectDeathDrops(player);
            else if (entity.getKillCredit() instanceof ServerPlayer killer) questBoard.onMobKill(killer, entity);
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
            if (player instanceof ServerPlayer serverPlayer) lifecycle.markActivity(serverPlayer);
            if (player instanceof ServerPlayer serverPlayer && questBoard.isQuestNpc(entity)) {
                questBoard.show(serverPlayer);
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            adminPolicy.apply(server, player);
            progression.restore(player);
            GachaService.Grant firstJoin = lifecycle.onJoin(player);
            if (firstJoin.rollsGranted() > 0) {
                player.sendSystemMessage(Component.literal("§aFern welcome gift: §f" + firstJoin.rollsGranted()
                        + " free gacha rolls§a. Use §f/gacha§a to view or §f/gacha roll§a to claim one."));
            }
            skillRuntime.setCooldownReduction(player.getUUID(), progression.cooldownReduction(player.getUUID()));
            skillRuntime.setManaUsageReduction(player.getUUID(), progression.manaUsageReduction(player.getUUID()));
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.getPlayer().getUUID();
            music.clear(id);
            lifecycle.onDisconnect(id);
            mainWorldState.remove(id);
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.PASS;
            lifecycle.markActivity(serverPlayer);
            if (hand == InteractionHand.MAIN_HAND
                    && ClassWeaponService.isMatching(serverPlayer.getMainHandItem(), classFor(serverPlayer), serverPlayer.getUUID())) {
                showPanel(serverPlayer);
                return InteractionResult.SUCCESS;
            }
            if (craftsman.use(serverPlayer, serverPlayer.getItemInHand(hand))) return InteractionResult.SUCCESS;
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (thirst.drinkWaterBottle(serverPlayer)) return InteractionResult.SUCCESS;
            thirst.splashWaterPotion(serverPlayer);
            ClassId clazz = classFor(serverPlayer);
            if (serverPlayer.isShiftKeyDown() && serverPlayer.getMainHandItem().isEmpty()
                    && isClassArena(serverPlayer)) {
                return showClassChangePanel(serverPlayer) > 0 ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            if (!serverPlayer.isShiftKeyDown() && clazz == ClassId.CRAFTSMAN
                    && serverPlayer.getMainHandItem().is(Items.CRAFTING_TABLE)) {
                return showCraftingPanel(serverPlayer) > 0 ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            if (!serverPlayer.isShiftKeyDown() && serverPlayer.getMainHandItem().isEmpty()) {
                return showPlayerMenu(serverPlayer) > 0 ? InteractionResult.SUCCESS : InteractionResult.FAIL;
            }
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (!(player instanceof ServerPlayer serverPlayer) || hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
            if (!ClassWeaponService.isMatching(serverPlayer.getMainHandItem(), classFor(serverPlayer), serverPlayer.getUUID())) return InteractionResult.PASS;
            lifecycle.markActivity(serverPlayer);
            showPanel(serverPlayer);
            return InteractionResult.SUCCESS;
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("fern")
                    .executes(ctx -> showPlayerMenu(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("minemas")
                            .executes(ctx -> enterMinemasWorld(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("return")
                            .executes(ctx -> showReturnPanel(ctx.getSource().getPlayerOrException()))
                            .then(Commands.literal("last").executes(ctx -> returnToLast(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("spawn").executes(ctx -> returnToWorldSpawn(ctx.getSource().getPlayerOrException())))));
            var adminCommand = (java.util.function.Predicate<net.minecraft.commands.CommandSourceStack>) source ->
                    source.isPlayer() && isAdmin((ServerPlayer) source.getEntity());
            var mobCommand = Commands.literal("mob").requires(adminCommand)
                    .then(Commands.literal("spawn").then(Commands.argument("type", StringArgumentType.word())
                            .executes(ctx -> eliteMobs.spawn(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "type"), 1) ? 1 : 0)
                            .then(Commands.argument("tier", IntegerArgumentType.integer(1, 5))
                                    .executes(ctx -> eliteMobs.spawn(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "type"), IntegerArgumentType.getInteger(ctx, "tier")) ? 1 : 0))))
                    .then(Commands.literal("despawn").executes(ctx -> eliteMobs.despawnNear(ctx.getSource().getPlayerOrException(), 32) > 0 ? 1 : 0)
                            .then(Commands.argument("radius", IntegerArgumentType.integer(1, 128))
                                    .executes(ctx -> eliteMobs.despawnNear(ctx.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(ctx, "radius")) > 0 ? 1 : 0)))
                    .then(Commands.literal("despawn-all").executes(ctx -> eliteMobs.despawnAll(ctx.getSource().getPlayerOrException()) > 0 ? 1 : 0));
            var questNpcCommand = Commands.literal("questnpc").requires(adminCommand)
                    .then(Commands.literal("spawn").executes(ctx -> { questBoard.spawnNpc(ctx.getSource().getPlayerOrException()); return 1; }));
            dispatcher.register(Commands.literal("fern").then(mobCommand).then(questNpcCommand));
            var adminPanelCommand = Commands.literal("admin").requires(adminCommand)
                    .executes(ctx -> FernAdminPanel.open(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("give")
                            .then(Commands.argument("target", StringArgumentType.word())
                                    .then(Commands.argument("item", StringArgumentType.word())
                                            .executes(ctx -> FernAdminPanel.give(ctx.getSource().getPlayerOrException(),
                                                    StringArgumentType.getString(ctx, "target"),
                                                    StringArgumentType.getString(ctx, "item")))
                                            .then(Commands.argument("amount", IntegerArgumentType.integer(1, 2304))
                                                    .executes(ctx -> FernAdminPanel.give(ctx.getSource().getPlayerOrException(),
                                                            StringArgumentType.getString(ctx, "target"),
                                                            StringArgumentType.getString(ctx, "item"),
                                                            IntegerArgumentType.getInteger(ctx, "amount")))))))
                    .then(Commands.literal("freebie")
                            .executes(ctx -> FernAdminPanel.requestFreebie(ctx.getSource().getPlayerOrException()))
                            .then(Commands.literal("confirm")
                                    .executes(ctx -> FernAdminPanel.freebie(ctx.getSource().getPlayerOrException()))));
            dispatcher.register(Commands.literal("fern").then(adminPanelCommand));
            dispatcher.register(Commands.literal("fern").then(Commands.literal("companion")
                    .then(Commands.literal("pair").executes(ctx -> issueCompanionPairing(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("revoke").executes(ctx -> revokeCompanionAccess(ctx.getSource().getPlayerOrException())))));
            var musicCommand = Commands.literal("music")
                    .executes(ctx -> music.list(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("list").executes(ctx -> music.list(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("stop").executes(ctx -> music.stop(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("play")
                            .then(Commands.argument("track", StringArgumentType.word())
                                    .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(FernMusicTracks.keys(), builder))
                                    .executes(ctx -> music.play(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "track")))));
            dispatcher.register(Commands.literal("fern").then(musicCommand));
            dispatcher.register(Commands.literal("craftsman")
                    .executes(ctx -> { craftsman.show(ctx.getSource().getPlayerOrException(), classFor(ctx.getSource().getPlayerOrException())); return 1; })
                    .then(Commands.literal("craft")
                            .then(Commands.argument("recipe", StringArgumentType.word())
                                    .executes(ctx -> craftsman.craft(ctx.getSource().getPlayerOrException(), classFor(ctx.getSource().getPlayerOrException()), StringArgumentType.getString(ctx, "recipe")) ? 1 : 0))));
            dispatcher.register(Commands.literal("quests")
                    .executes(ctx -> { questBoard.show(ctx.getSource().getPlayerOrException()); return 1; })
                    .then(Commands.literal("claim")
                            .then(Commands.argument("quest", StringArgumentType.word())
                                    .executes(ctx -> questBoard.claim(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "quest")) ? 1 : 0))));
            dispatcher.register(Commands.literal("gacha")
                    .executes(ctx -> showGacha(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("roll")
                            .executes(ctx -> rollGacha(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("ten")
                            .executes(ctx -> tenDrawGacha(ctx.getSource().getPlayerOrException()))));
            dispatcher.register(Commands.literal("leaderboard")
                    .executes(ctx -> showWeeklyLeaderboard(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("playtime")
                            .executes(ctx -> showWeeklyLeaderboard(ctx.getSource().getPlayerOrException()))));
            dispatcher.register(Commands.literal("arcana")
                    .executes(ctx -> showArcana(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("use")
                            .then(Commands.argument("talent", StringArgumentType.word())
                                    .executes(ctx -> useArcana(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "talent"))))));
            dispatcher.register(Commands.literal("skills")
                    .executes(ctx -> showPanel(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("panel").executes(ctx -> showPanel(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("close").executes(ctx -> { ctx.getSource().getPlayerOrException().sendSystemMessage(Component.literal("§7Forge panel closed.")); return 1; }))
                    .then(Commands.literal("cast").then(Commands.argument("skill", StringArgumentType.word())
                            .executes(ctx -> cast(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "skill")))))
                    .then(Commands.literal("upgrade").then(Commands.argument("track", StringArgumentType.word())
                            .executes(ctx -> upgrade(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "track")))))
                    .then(Commands.literal("mana").then(Commands.argument("enabled", BoolArgumentType.bool())
                            .executes(ctx -> setManaHud(ctx.getSource().getPlayerOrException(), BoolArgumentType.getBool(ctx, "enabled")))))
                    .then(Commands.literal("bind").then(Commands.argument("slot", IntegerArgumentType.integer(1, 18))
                            .then(Commands.argument("skill", StringArgumentType.word())
                                    .executes(ctx -> bind(ctx.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(ctx, "slot"), StringArgumentType.getString(ctx, "skill"))))))
                    .then(Commands.literal("unbind").then(Commands.argument("slot", IntegerArgumentType.integer(1, 18))
                                    .executes(ctx -> unbind(ctx.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(ctx, "slot"))))
                    ));
            dispatcher.register(Commands.literal("class")
                    .executes(ctx -> showClassStatus(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("choose").then(Commands.argument("class", StringArgumentType.word())
                            .executes(ctx -> chooseClass(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "class")))))
                    .then(Commands.literal("weapon").executes(ctx -> ClassWeaponService.grant(ctx.getSource().getPlayerOrException(), classFor(ctx.getSource().getPlayerOrException())) ? 1 : 0)));
            dispatcher.register(Commands.literal("quality")
                    .then(Commands.literal("list").executes(ctx -> listQuality(ctx.getSource().getPlayerOrException())))
                    .then(Commands.argument("preset", StringArgumentType.word())
                            .executes(ctx -> setQuality(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "preset")))));
            dispatcher.register(Commands.literal("waypoints")
                    .executes(ctx -> { waypoints.list(ctx.getSource().getPlayerOrException(), ""); return 1; })
                    .then(Commands.argument("category", StringArgumentType.word())
                            .executes(ctx -> {
                                ServerPlayer player = ctx.getSource().getPlayerOrException();
                                String value = StringArgumentType.getString(ctx, "category");
                                if (value.equalsIgnoreCase("class") || value.matches("(?i)class-\\d{3}")) {
                                    return teleportWaypoint(player, value) ? 1 : 0;
                                }
                                waypoints.list(player, value);
                                return 1;
                            })));
            dispatcher.register(Commands.literal("waypoint")
                    .then(Commands.argument("name", StringArgumentType.word())
                            .executes(ctx -> teleportWaypoint(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "name")) ? 1 : 0)));
            dispatcher.register(Commands.literal("claims")
                    .then(Commands.literal("request")
                            .then(Commands.argument("minX", IntegerArgumentType.integer(-29999984, 29999984))
                            .then(Commands.argument("minY", IntegerArgumentType.integer(-2048, 2048))
                            .then(Commands.argument("minZ", IntegerArgumentType.integer(-29999984, 29999984))
                            .then(Commands.argument("maxX", IntegerArgumentType.integer(-29999984, 29999984))
                            .then(Commands.argument("maxY", IntegerArgumentType.integer(-2048, 2048))
                            .then(Commands.argument("maxZ", IntegerArgumentType.integer(-29999984, 29999984))
                                    .executes(ctx -> requestClaim(ctx.getSource().getPlayerOrException(),
                                            IntegerArgumentType.getInteger(ctx, "minX"), IntegerArgumentType.getInteger(ctx, "minY"), IntegerArgumentType.getInteger(ctx, "minZ"),
                                            IntegerArgumentType.getInteger(ctx, "maxX"), IntegerArgumentType.getInteger(ctx, "maxY"), IntegerArgumentType.getInteger(ctx, "maxZ"))))))))))
                    .then(Commands.literal("confirm")
                            .then(Commands.argument("code", StringArgumentType.word())
                            .then(Commands.argument("phrase", StringArgumentType.word())
                            .then(Commands.argument("ack", StringArgumentType.word())
                                    .executes(ctx -> confirmClaim(ctx.getSource().getPlayerOrException(),
                                            StringArgumentType.getString(ctx, "code"), StringArgumentType.getString(ctx, "phrase"), StringArgumentType.getString(ctx, "ack")))))))
                    .then(Commands.literal("cancel").executes(ctx -> cancelClaim(ctx.getSource().getPlayerOrException()))));
            dispatcher.register(Commands.literal("forge")
                    .then(Commands.literal("shop")
                            .then(Commands.literal("spawn")
                                    .requires(source -> source.isPlayer() && source.getServer().getPlayerList().isOp(((ServerPlayer) source.getEntity()).nameAndId()))
                                    .executes(ctx -> { vendor.spawn(ctx.getSource().getPlayerOrException()); return 1; }))
                            .then(Commands.literal("list").executes(ctx -> { vendor.list(ctx.getSource().getPlayerOrException()); return 1; }))
                            .then(Commands.literal("buy")
                                    .then(Commands.argument("item", StringArgumentType.word())
                                    .then(Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                                            .executes(ctx -> vendor.buy(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "item"), IntegerArgumentType.getInteger(ctx, "amount")) ? 1 : 0)))))
                    .then(Commands.literal("drink").executes(ctx -> drink(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("difficulty")
                            .requires(source -> source.isPlayer() && source.getServer().getPlayerList().isOp(((ServerPlayer) source.getEntity()).nameAndId()))
                            .then(Commands.literal("status").executes(ctx -> showDifficulty(ctx.getSource().getPlayerOrException())))
                            .then(Commands.argument("mode", StringArgumentType.word())
                                    .suggests((ctx, builder) -> net.minecraft.commands.SharedSuggestionProvider.suggest(List.of("nightmare", "hard"), builder))
                                    .executes(ctx -> setDifficulty(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "mode")))))
                    .then(Commands.literal("notice")
                            .requires(source -> source.isPlayer() && source.getServer().getPlayerList().isOp(((ServerPlayer) source.getEntity()).nameAndId()))
                            .then(Commands.argument("title", StringArgumentType.word())
                            .then(Commands.argument("message", StringArgumentType.greedyString())
                                    .executes(ctx -> broadcastNotice(ctx.getSource().getServer(),
                                            StringArgumentType.getString(ctx, "title"), StringArgumentType.getString(ctx, "message")))))));
        });
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STARTED.register(this::applyWorldBorder);
        ServerLifecycleEvents.SERVER_STARTED.register(server -> { if (difficulty.enabled()) server.setDifficulty(Difficulty.HARD, true); });
        ServerLifecycleEvents.SERVER_STARTED.register(this::startCompanionBridge);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (companionBridge != null) { companionBridge.close(); companionBridge = null; }
            if (claimStorage != null) claimStorage.save(claims);
            vendor.save();
            questBoard.save();
        });
        LOGGER.info("Forge Solo Subseason Fabric {} initialized; loaded claims={}, claim storage ready={}", config.version(), Math.max(0, loadedClaims), claimStorageReady);
    }

    private void tick(MinecraftServer server) {
        expireCompanionToggles(server);
        if (server.getTickCount() % 10 != 0) return;
        List<ServerPlayer> tickPlayers = List.copyOf(server.getPlayerList().getPlayers());
        for (ServerPlayer player : tickPlayers) {
            if (isMainWorld(player)) {
                lastMainWorldPlaces.put(player.getUUID(), new ReturnPoint(
                        player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
                mainWorldState.put(player.getUUID(), true);
            } else if (Boolean.TRUE.equals(mainWorldState.put(player.getUUID(), false))) {
                saveLastMainWorldPlaces();
            }
        }
        pendingClaims.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= System.currentTimeMillis());
        for (ServerPlayer player : tickPlayers) {
            UUID id = player.getUUID();
            playerClasses.tick(player, 10L);
            if (server.getTickCount() % 20 == 0) {
                GachaService.Grant playtime = lifecycle.recordConnectedSecond(player);
                if (playtime.rollsGranted() > 0) {
                    player.sendSystemMessage(Component.literal("§bFern playtime reward: §f+" + playtime.rollsGranted()
                            + " gacha roll§b earned after one hour of connected playtime."));
                }
                AfkKickPolicy.Decision afkDecision = lifecycle.afkDecision(player);
                if (afkDecision == AfkKickPolicy.Decision.WARN) {
                    player.sendSystemMessage(Component.literal("§eYou have been inactive for four minutes. Move or interact within one minute to avoid being kicked."));
                } else if (afkDecision == AfkKickPolicy.Decision.KICK) {
                    player.connection.disconnect(Component.literal("You were kicked for five minutes of inactivity."));
                    continue;
                }
            }
            if (!adminPolicy.isGranted(player) && classFor(player) == ClassId.NOVICE && playerClasses.needsArenaArrival(id)) {
                if (waypoints.isWorldLoaded(server, "forge_class_arena")) {
                    classArenaMissingNoticeAt.remove(id);
                    if (teleportWaypoint(player, "class-001")) {
                        playerClasses.markArenaArrival(id);
                        player.sendSystemMessage(Component.literal("§dYou have arrived at the Class Change Arena. Choose your permanent class with §f/class choose <class>§d."));
                        showClassChangePanel(player);
                    }
                } else {
                    long now = System.currentTimeMillis();
                    long last = classArenaMissingNoticeAt.getOrDefault(id, 0L);
                    if (now - last >= 30_000L) {
                        classArenaMissingNoticeAt.put(id, now);
                        player.sendSystemMessage(Component.literal("§cThe Class Change Arena is not installed yet. An administrator must add the Fern arena datapack and restart the server."));
                    }
                }
            }
            if (server.getTickCount() % 20 == 0) FernItemBindingService.bindInventory(player);
            skillRuntime.regenerate(id, config.manaRegenPerSecond() / 2.0);
            if (BedrockCompatibility.isBedrockPlayer(id) || settings.getOrDefault(id, PlayerSettings.defaults()).manaHud()) sendLegacyHud(player);
            if (server.getTickCount() % 20 == 0) { thirst.tick(player); difficulty.tick(player); }
        }
        vendor.tick(System.currentTimeMillis());
    }

    private void applyWorldBorder(MinecraftServer server) {
        if (!config.worldBorderEnabled()) return;
        for (var level : server.getAllLevels()) {
            var border = level.getWorldBorder();
            border.setCenter(config.worldBorderCenterX(), config.worldBorderCenterZ());
            border.setSize(config.worldBorderDiameter());
        }
        LOGGER.info("Applied Fern world border: center=({}, {}), diameter={} blocks; chunks generate on demand inside the border.",
                config.worldBorderCenterX(), config.worldBorderCenterZ(), config.worldBorderDiameter());
    }

    private int requestClaim(ServerPlayer player, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        if (!claimStorageReady) { player.sendSystemMessage(Component.literal("§cClaims are disabled because persistent storage is unavailable.")); return 0; }
        var area = new ImmutableClaimsService.Cuboid(Math.min(minX, maxX), Math.min(minY, maxY), Math.min(minZ, maxZ), Math.max(minX, maxX), Math.max(minY, maxY), Math.max(minZ, maxZ));
        String code = Integer.toString(ThreadLocalRandom.current().nextInt(100000, 1000000));
        pendingClaims.put(player.getUUID(), new PendingClaim(area, code, System.currentTimeMillis() + 300_000));
        player.sendSystemMessage(Component.literal("§eClaim request staged for §f" + area + "§e."));
        player.sendSystemMessage(Component.literal("§6Three confirmations are required within 5 minutes."));
        player.sendSystemMessage(Component.literal("§7Run: §f/claims confirm " + code + " CLAIM_FOREVER I_UNDERSTAND"));
        player.sendSystemMessage(Component.literal("§7The area is permanent for normal players: no delete or resize command exists."));
        return 1;
    }

    private int confirmClaim(ServerPlayer player, String code, String phrase, String acknowledgement) {
        PendingClaim pending = pendingClaims.get(player.getUUID());
        if (pending == null || pending.expiresAtMillis() <= System.currentTimeMillis()) { pendingClaims.remove(player.getUUID()); player.sendSystemMessage(Component.literal("§cNo active claim request. Start with /claims request.")); return 0; }
        if (!pending.code().equals(code) || !"CLAIM_FOREVER".equals(phrase) || !"I_UNDERSTAND".equals(acknowledgement)) { player.sendSystemMessage(Component.literal("§cConfirmation failed. The code and both exact phrases must match.")); return 0; }
        String world = player.level().dimension().identifier().toString();
        var confirmation = new ThreeFactorConfirmation(player.getUUID(), world, pending.area(), "CLAIM FOREVER", code, acknowledgement, code, acknowledgement);
        var result = claims.createClaim(player.getUUID(), world, pending.area(), confirmation);
        if (result != ImmutableClaimsService.ClaimResult.CREATED) { player.sendSystemMessage(Component.literal("§cClaim rejected: §f" + result)); return 0; }
        pendingClaims.remove(player.getUUID());
        if (!claimStorage.save(claims)) LOGGER.error("Claim created in memory but could not be persisted immediately.");
        player.sendSystemMessage(Component.literal("§aClaim created permanently. Normal players cannot delete or resize it."));
        return 1;
    }

    private int cancelClaim(ServerPlayer player) { pendingClaims.remove(player.getUUID()); player.sendSystemMessage(Component.literal("§7Pending claim request cancelled.")); return 1; }
    private int broadcastNotice(MinecraftServer server, String title, String message) {
        Component titleText = Component.literal("◆ " + title.toUpperCase(java.util.Locale.ROOT))
                .withStyle(style -> style.withFont(new FontDescription.Resource(Identifier.parse("forge_solo:forge"))));
        Component subtitleText = Component.literal(message)
                .withStyle(style -> style.withFont(new FontDescription.Resource(Identifier.parse("forge_solo:forge"))));
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.playSound(ForgeSoloSounds.NOTICE, 0.75f, 1.0f);
            player.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 20));
            player.connection.send(new ClientboundSetTitleTextPacket(titleText));
            player.connection.send(new ClientboundSetSubtitleTextPacket(subtitleText));
        }
        LOGGER.info("Broadcast notice: {} — {}", title, message);
        return 1;
    }
    private int showGacha(ServerPlayer player) {
        GachaService.PlayerState state = lifecycle.state(player.getUUID());
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            String content = "AVAILABLE ROLLS  " + state.rollsAvailable()
                    + "\n\nOdds: Arcana 0.05% · Diamond armor 40% · Reroll 35%"
                    + "\nNetherite armor 14.95% · Skill points 5% · Subworld 5%"
                    + (lifecycle.arcana(player.getUUID()).isEmpty() ? "" : "\n\nUNLOCKED ARCANA  " + String.join(", ", lifecycle.arcana(player.getUUID())));
            BedrockFormService.showButtons(player, "FERN GACHA", content,
                    List.of("ROLL ONCE", "TEN-DRAW BUNDLE", "CLOSE"),
                    index -> { if (index == 0) rollGacha(player); else if (index == 1) tenDrawGacha(player); });
            return 1;
        }
        player.sendSystemMessage(Component.literal("§d§lFERN GACHA §8— §fAvailable rolls: §e" + state.rollsAvailable()));
        player.sendSystemMessage(Component.literal("§7First join grants 3 rolls; one connected hour grants 1 more. Use §f/gacha ten§7 for an atomic ten-draw bundle. Paid rerolls are fulfilled only by a trusted redeem integration."));
        player.sendSystemMessage(Component.literal("§8Odds: §dArcana 0.05% §8| §bDiamond armor 40% §8| §e+1 reroll 35% §8| §7Netherite armor 14.95% §8| §a2 skill points 5% §8| §6Personal subworld entitlement 5%"));
        if (!lifecycle.arcana(player.getUUID()).isEmpty()) {
            player.sendSystemMessage(Component.literal("§dUnlocked Arcana: §f" + String.join(", ", lifecycle.arcana(player.getUUID()))));
        }
        return 1;
    }
    private int showWeeklyLeaderboard(ServerPlayer player) {
        List<WeeklyPlaytimeService.Entry> entries = lifecycle.weeklyLeaderboard();
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            String content = entries.isEmpty() ? "No active playtime has been recorded this week."
                    : java.util.stream.IntStream.range(0, Math.min(10, entries.size()))
                    .mapToObj(i -> (i + 1) + ". " + entries.get(i).displayName() + " · " + formatPlaytime(entries.get(i).activeMillis()))
                    .collect(Collectors.joining("\n"));
            BedrockFormService.showButtons(player, "WEEKLY LEADERBOARD", content,
                    List.of("REFRESH", "CLOSE"), index -> { if (index == 0) showWeeklyLeaderboard(player); });
            return 1;
        }
        player.sendSystemMessage(Component.literal("§6§lWEEKLY PLAYTIME LEADERBOARD §8— §fWeek of " + lifecycle.weeklyKey() + " UTC"));
        if (entries.isEmpty()) {
            player.sendSystemMessage(Component.literal("§7No active playtime has been recorded this week."));
            return 1;
        }
        int limit = Math.min(10, entries.size());
        for (int index = 0; index < limit; index++) {
            WeeklyPlaytimeService.Entry entry = entries.get(index);
            String reward = index == 0 ? " §e— 5 gacha rolls" : index < 3 ? " §e— 3 gacha rolls" : "";
            player.sendSystemMessage(Component.literal("§f" + (index + 1) + ". §b" + entry.displayName()
                    + " §7— §f" + formatPlaytime(entry.activeMillis()) + reward));
        }
        player.sendSystemMessage(Component.literal("§8AFK time is excluded. Rewards are granted once when the week rolls over on Monday."));
        return 1;
    }
    private static String formatPlaytime(long millis) {
        long minutes = millis / 60_000L;
        return (minutes / 60L) + "h " + (minutes % 60L) + "m";
    }
    private int rollGacha(ServerPlayer player) {
        GachaService.Roll roll;
        try {
            roll = lifecycle.roll(player.getUUID());
        } catch (IllegalStateException error) {
            player.sendSystemMessage(Component.literal("§cYou have no gacha rolls available."));
            return 0;
        }
        announceGachaRoll(player, roll);
        return 1;
    }
    private int tenDrawGacha(ServerPlayer player) {
        java.util.List<GachaService.Roll> rolls;
        try {
            rolls = lifecycle.tenDraw(player.getUUID());
        } catch (IllegalStateException error) {
            player.sendSystemMessage(Component.literal("§cYou need 10 available gacha rolls for a ten-draw bundle."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("§d§lTEN-DRAW RESULTS §8— §fArcana remains a 0.05% chance per draw."));
        for (GachaService.Roll roll : rolls) announceGachaRoll(player, roll);
        player.sendSystemMessage(Component.literal("§7Ten draws completed atomically. Any +1 reroll results were added after the bundle."));
        return 1;
    }
    private void announceGachaRoll(ServerPlayer player, GachaService.Roll roll) {
        switch (roll.outcome()) {
            case ARCANA -> player.sendSystemMessage(Component.literal("§d✦ ARCANA WON: §f" + roll.arcanaTalent().displayName()
                    + "§d — unlocked permanently."));
            case DIAMOND_ARMOR -> { grantArmor(player, false); player.sendSystemMessage(Component.literal("§b✦ Diamond armor set granted.")); }
            case NETHERITE_ARMOR -> { grantArmor(player, true); player.sendSystemMessage(Component.literal("§7✦ Netherite armor set granted.")); }
            case ONE_REROLL -> player.sendSystemMessage(Component.literal("§e✦ One additional gacha reroll granted."));
            case TWO_TIMES_SKILL_UPGRADE -> { progression.awardUpgradePoints(player.getUUID(), 2); player.sendSystemMessage(Component.literal("§a✦ Two upgrade points granted.")); }
            case PERSONAL_SUBWORLD -> player.sendSystemMessage(Component.literal("§6✦ Personal subworld entitlement recorded. The removed subworld gameplay is not activated until a future server design explicitly restores it."));
        }
    }
    private int showArcana(ServerPlayer player) {
        var unlocked = lifecycle.arcana(player.getUUID());
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            List<ArcanaCatalog.Talent> talents = ArcanaCatalog.all();
            List<String> labels = talents.stream().map(t -> (unlocked.contains(t.id()) ? "USE · " : "LOCKED · ") + t.displayName()).toList();
            BedrockFormService.showButtons(player, "ARCANA TALENTS",
                    "UNLOCKED  " + unlocked.size() + "/6\nChoose an unlocked talent to activate it.",
                    labels, index -> { if (index >= 0 && index < talents.size() && unlocked.contains(talents.get(index).id())) useArcana(player, talents.get(index).id()); });
            return 1;
        }
        player.sendSystemMessage(Component.literal("§d§lARCANA TALENTS §8— §fUnlocked: §e" + unlocked.size() + "/6"));
        for (ArcanaCatalog.Talent talent : ArcanaCatalog.all()) {
            boolean has = unlocked.contains(talent.id());
            player.sendSystemMessage(has
                    ? clickable("§a[ USE ] §f" + talent.displayName(), "/arcana use " + talent.id(), talent.description())
                    : Component.literal("§8[ LOCKED ] §7" + talent.displayName()));
        }
        return 1;
    }
    private int useArcana(ServerPlayer player, String talentId) {
        ArcanaCatalog.Talent talent = ArcanaCatalog.byId(talentId);
        if (talent == null || !lifecycle.hasArcana(player.getUUID(), talentId)) {
            player.sendSystemMessage(Component.literal("§cThat Arcana talent is not unlocked for you."));
            return 0;
        }
        SkillDefinition skill = arcanaSkill(talent);
        skillRuntime.setCooldownReduction(player.getUUID(), progression.cooldownReduction(player.getUUID()));
        skillRuntime.setManaUsageReduction(player.getUUID(), progression.manaUsageReduction(player.getUUID()));
        if (!effects.cast(player, skill, adminPolicy.playerLevel(player), adminPolicy.skillLevel(player))) return 0;
        player.sendSystemMessage(Component.literal("§dArcana used: §f" + talent.displayName()));
        return 1;
    }
    private SkillDefinition arcanaSkill(ArcanaCatalog.Talent talent) {
        var action = switch (talent.id()) {
            case "arcana.flame.incendiary_attack" -> com.forgemagic.api.SkillAction.PROJECTILE_DAMAGE;
            case "arcana.flame.war_gods_rage" -> com.forgemagic.api.SkillAction.DAMAGE_REDUCTION;
            case "arcana.frost.frost_bite" -> com.forgemagic.api.SkillAction.SLOW;
            case "arcana.frost.peerless_tang_jade_empress_scorpion" -> com.forgemagic.api.SkillAction.ROOT;
            case "arcana.light.blinding_light" -> com.forgemagic.api.SkillAction.GLOW;
            case "arcana.light.baldys_might" -> com.forgemagic.api.SkillAction.HEAL;
            default -> com.forgemagic.api.SkillAction.NONE;
        };
        return new SkillDefinition(talent.id(), com.forgemagic.api.SkillTier.MYTHIC, 25, 120, 1, action,
                talent.displayName(), talent.description());
    }
    private void grantArmor(ServerPlayer player, boolean netherite) {
        var items = netherite
                ? List.of(Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS)
                : List.of(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS);
        for (var item : items) {
            ItemStack stack = new ItemStack(item);
            if (!player.getInventory().add(stack)) player.drop(stack, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
    }
    private int showPanel(ServerPlayer player) {
        ClassId clazz = classFor(player);
        if (clazz == ClassId.NOVICE) {
            return showClassChangePanel(player);
        }
        var skills = ContentCatalog.routeSkills(clazz);
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            boolean opened = BedrockFormService.showSkillPanel(player, skills,
                    progression.upgradePoints(player.getUUID()),
                    progression.cooldownReduction(player.getUUID()),
                    progression.manaUsageReduction(player.getUUID()),
                    progression.strengthEnhancement(player.getUUID()),
                    action -> panelAction(player, action));
            if (opened) return 1;

            player.sendSystemMessage(Component.literal(
                    "§cForge Solo could not open the Bedrock skill menu. Check the server console for the Bedrock form diagnostic."));
            return 0;
        }
        if (ServerPlayNetworking.canSend(player, ForgeSoloPayloads.PANEL_OPEN_TYPE)) {
            String skillIds = skills.stream().map(SkillDefinition::id).collect(Collectors.joining(","));
            String panelData = clazz.name() + "|" + progression.upgradePoints(player.getUUID())
                    + "|" + progression.cooldownReduction(player.getUUID())
                    + "|" + progression.manaUsageReduction(player.getUUID())
                    + "|" + progression.strengthEnhancement(player.getUUID())
                    + "|" + skillIds;
            ServerPlayNetworking.send(player, new ForgeSoloPayloads.PanelOpenPayload(panelData));
            return 1;
        }
        player.sendSystemMessage(Component.literal("§2§l✦ FORGE / SKILL DECK")
                .withStyle(style -> style.withFont(new FontDescription.Resource(Identifier.parse("forge_solo:forge")))));
        player.sendSystemMessage(Component.literal("§8CLASS §f" + clazz.name() + "  §8•  §9MANA §f" + manaText(player)
                + "  §8•  §3THIRST §f" + thirst.bar(player.getUUID())));
        player.sendSystemMessage(Component.literal("§8────────────────────────────────────────"));
        player.sendSystemMessage(Component.literal("§7Select an ability below. Mana and cooldowns are validated server-side."));
        for (int i = 0; i < skills.size(); i++) {
            SkillDefinition skill = skills.get(i);
            player.sendSystemMessage(clickable("§8[ §b" + String.format(java.util.Locale.ROOT, "%02d", i + 1)
                    + " §8] §f" + skill.displayName() + " §a▶ CAST", "/skills cast " + skill.id(), skill.description()));
        }
        showUpgradeLines(player);
        player.sendSystemMessage(Component.literal("§8────────────────────────────────────────"));
        player.sendSystemMessage(clickable("§8[ CLOSE DECK ]", "/skills close", "Close the skill deck."));
        return 1;
    }
    private int showClassChangePanel(ServerPlayer player) {
        ClassId current = classFor(player);
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            List<ClassId> options = List.of(ClassId.LUMBER, ClassId.MINER, ClassId.CRAFTSMAN, ClassId.MARKSMAN, ClassId.HEALER);
            if (BedrockFormService.showClassPanel(player, options, chosen -> chooseClass(player, chosen.name()))) return 1;
        }
        player.sendSystemMessage(Component.literal("§d§lCLASS CHANGE PANEL §8— §fClass Change Arena only"));
        if (current != ClassId.NOVICE) {
            player.sendSystemMessage(Component.literal("§aYour permanent class is §f" + current.name() + "§a. Class changes are locked after selection."));
        } else {
            player.sendSystemMessage(Component.literal("§7Click a class button when your three-day unlock is ready."));
            for (ClassId option : new ClassId[]{ClassId.HEALER, ClassId.MINER, ClassId.MARKSMAN, ClassId.LUMBER, ClassId.CRAFTSMAN}) {
                player.sendSystemMessage(clickable("§a[ " + option.name() + " ]", "/class choose " + option.name(), "Choose " + option.name()));
            }
        }
        player.sendSystemMessage(clickable("§8[ CLOSE ]", "/skills close", "Close class-change popup; crouch and right-click empty air here to reopen it."));
        return 1;
    }
    private MutableComponent clickable(String label, String command, String hover) {
        return Component.literal(label).withStyle(style -> style.withClickEvent(new ClickEvent.RunCommand(command)).withHoverEvent(new net.minecraft.network.chat.HoverEvent.ShowText(Component.literal(hover))));
    }
    private boolean isClassArena(ServerPlayer player) {
        return player.level().dimension().identifier().getPath().equals("forge_class_arena");
    }
    private int showCraftingPanel(ServerPlayer player) { craftsman.show(player, classFor(player)); return 1; }
    private int showPlayerMenu(ServerPlayer player) {
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            return BedrockFormService.showMenuPanel(player, action -> panelAction(player, action)) ? 1 : 0;
        }
        if (ServerPlayNetworking.canSend(player, ForgeSoloPayloads.PANEL_OPEN_TYPE)) {
            String entries = "Skills>skills panel;Quest Board>quests;Waypoints>waypoints;Escher Dungeon>waypoint dungeon;Class Change>waypoint class;Vendor>forge shop list;Minemas Christmas World>fern minemas;Minemas Status>minemas status;Join Minemas>minemas join;Minemas Leaderboard>minemas leaderboard;Minemas Rewards>minemas rewards;Minemas Party Create>minemas party create;Minemas Party Accept>minemas party accept;Minemas Party Decline>minemas party decline;Minemas Party Leave>minemas party leave;Minemas Party Info>minemas party info;Minemas Party Leaderboard>minemas party leaderboard;Minemas Party Disband>minemas party disband"
                    + (isMainWorld(player) ? "" : ";Return to Main World>fern return")
                    + (isAdmin(player) ? ";ADMIN SECTION>fern admin" : "");
            ServerPlayNetworking.send(player, new ForgeSoloPayloads.PanelOpenPayload("MENU|FERN MENU|" + entries));
            return 1;
        }
        player.sendSystemMessage(Component.literal("§2§lFERN MENU §8— §fClick an option"));
        player.sendSystemMessage(clickable("§a[ SKILLS ]", "/skills panel", "Open your clickable skill panel"));
        player.sendSystemMessage(clickable("§3[ QUEST BOARD ]", "/quests", "View your daily quest progress"));
        player.sendSystemMessage(clickable("§5[ ESCHER DUNGEON ]", "/waypoint dungeon", "Enter the Escher Dungeon"));
        player.sendSystemMessage(clickable("§b[ CLASS CHANGE ]", "/waypoint class", "Travel to the Class Change Arena"));
        player.sendSystemMessage(clickable("§6[ VENDOR ]", "/forge shop list", "Open the Forge Vendor stock"));
        player.sendSystemMessage(clickable("§c[ MINEMAS CHRISTMAS WORLD ]", "/fern minemas", "Travel to the Minemas Christmas event world"));
        if (!isMainWorld(player)) player.sendSystemMessage(clickable("§e[ RETURN TO MAIN WORLD ]", "/fern return", "Choose Last Seen Place or World Spawn"));
        player.sendSystemMessage(clickable("§8[ CLOSE ]", "/skills close", "Close the Fern menu"));
        return 1;
    }
    private int enterMinemasWorld(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) return 0;
        ServerLevel christmas = java.util.stream.StreamSupport.stream(server.getAllLevels().spliterator(), false)
                .filter(level -> level.dimension().identifier().toString().equals("fern:forge_christmas_test"))
                .findFirst().orElse(null);
        if (christmas == null) {
            player.sendSystemMessage(Component.literal("§cThe Minemas Christmas world is currently unavailable."));
            return 0;
        }
        if (isMainWorld(player)) rememberMainWorldPlace(player);
        BlockPos safe = findSafeMainWorldLanding(christmas, 140.5, 22.0, 103.5);
        if (safe == null) {
            player.sendSystemMessage(Component.literal("§cThe Christmas arrival point is not safe or loaded. No teleport was performed."));
            return 0;
        }
        if (!player.teleportTo(christmas, safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5,
                Set.of(), player.getYRot(), player.getXRot(), false)) {
            player.sendSystemMessage(Component.literal("§cThe server rejected the Christmas world teleport."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("§cWelcome to the Minemas Christmas World! §fUse the Fern Menu to travel."));
        return 1;
    }
    private int showReturnPanel(ServerPlayer player) {
        if (isMainWorld(player)) {
            player.sendSystemMessage(Component.literal("§7You are already in the main world."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("§e§lRETURN TO MAIN WORLD §8— §fChoose a destination"));
        ReturnPoint point = lastMainWorldPlaces.get(player.getUUID());
        if (point != null) {
            player.sendSystemMessage(clickable("§a[ LAST SEEN PLACE ]", "/fern return last", "Return to your saved main-world location"));
        } else {
            player.sendSystemMessage(Component.literal("§8[ LAST SEEN PLACE ] §7No main-world location saved yet."));
        }
        player.sendSystemMessage(clickable("§b[ WORLD SPAWN ]", "/fern return spawn", "Return to the main-world spawn"));
        player.sendSystemMessage(clickable("§8[ CLOSE ]", "/skills close", "Close return menu"));
        return 1;
    }
    private int returnToLast(ServerPlayer player) {
        ReturnPoint point = lastMainWorldPlaces.get(player.getUUID());
        if (point == null) { player.sendSystemMessage(Component.literal("§cNo main-world Last Seen Place is saved.")); return 0; }
        MinecraftServer server = player.level().getServer();
        if (server == null || !isMainWorld(player)) {
            ServerLevel overworld = server == null ? null : server.overworld();
            if (overworld == null) return 0;
            BlockPos safe = findSafeMainWorldLanding(overworld, point.x(), point.y(), point.z());
            if (safe == null) {
                player.sendSystemMessage(Component.literal("§cYour saved Last Seen Place is no longer safe or loaded. Use §f/fern return spawn§c instead."));
                return 0;
            }
            if (!player.teleportTo(overworld, safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5,
                    Set.of(), point.yaw(), point.pitch(), false)) {
                player.sendSystemMessage(Component.literal("§cThe server rejected the Last Seen Place teleport."));
                return 0;
            }
            player.sendSystemMessage(Component.literal("§aReturned safely to your Last Seen Place in the main world."));
            return 1;
        }
        return 0;
    }
    private int returnToWorldSpawn(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        if (server == null) return 0;
        ServerLevel overworld = server.overworld();
        var respawn = overworld.getRespawnData();
        var spawn = respawn.pos();
        BlockPos safe = findSafeMainWorldLanding(overworld, spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5);
        if (safe == null) {
            player.sendSystemMessage(Component.literal("§cThe main-world spawn has no safe loaded landing nearby. No teleport was performed."));
            return 0;
        }
        if (!player.teleportTo(overworld, safe.getX() + 0.5, safe.getY(), safe.getZ() + 0.5,
                Set.of(), respawn.yaw(), respawn.pitch(), false)) {
            player.sendSystemMessage(Component.literal("§cThe server rejected the main-world spawn teleport."));
            return 0;
        }
        player.sendSystemMessage(Component.literal("§aReturned safely to the main-world spawn."));
        return 1;
    }
    private BlockPos findSafeMainWorldLanding(ServerLevel level, double x, double y, double z) {
        BlockPos origin = BlockPos.containing(x, y, z);
        int[] verticalOffsets = {0, 1, -1, 2, -2, 3, -3};
        for (int radius = 0; radius <= 4; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
                    for (int dy : verticalOffsets) {
                        BlockPos feet = origin.offset(dx, dy, dz);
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
    private boolean teleportWaypoint(ServerPlayer player, String requested) {
        if (isMainWorld(player)) rememberMainWorldPlace(player);
        return waypoints.teleport(player, requested);
    }
    private void rememberMainWorldPlace(ServerPlayer player) {
        lastMainWorldPlaces.put(player.getUUID(), new ReturnPoint(
                player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot()));
        mainWorldState.put(player.getUUID(), true);
        saveLastMainWorldPlaces();
    }
    private void loadLastMainWorldPlaces() {
        if (!Files.isRegularFile(MAIN_WORLD_RETURN_FILE)) return;
        Properties properties = new Properties();
        try (var input = Files.newInputStream(MAIN_WORLD_RETURN_FILE)) {
            properties.load(input);
            for (String key : properties.stringPropertyNames()) {
                try {
                    UUID id = UUID.fromString(key);
                    String[] values = properties.getProperty(key, "").split(",");
                    if (values.length != 5) continue;
                    double x = Double.parseDouble(values[0]);
                    double y = Double.parseDouble(values[1]);
                    double z = Double.parseDouble(values[2]);
                    float yaw = Float.parseFloat(values[3]);
                    float pitch = Float.parseFloat(values[4]);
                    if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                            || !Float.isFinite(yaw) || !Float.isFinite(pitch)
                            || Math.abs(x) > 30_000_000 || Math.abs(z) > 30_000_000
                            || y < -2048 || y > 4096) continue;
                    lastMainWorldPlaces.put(id, new ReturnPoint(x, y, z, yaw, pitch));
                } catch (RuntimeException ignored) { }
            }
        } catch (Exception error) {
            LOGGER.warn("Could not load Fern main-world return locations", error);
        }
    }
    private void saveLastMainWorldPlaces() {
        try {
            Files.createDirectories(MAIN_WORLD_RETURN_FILE.getParent());
            Properties properties = new Properties();
            lastMainWorldPlaces.forEach((id, point) -> properties.setProperty(id.toString(),
                    point.x() + "," + point.y() + "," + point.z() + "," + point.yaw() + "," + point.pitch()));
            Path temporary = MAIN_WORLD_RETURN_FILE.resolveSibling(MAIN_WORLD_RETURN_FILE.getFileName() + ".tmp");
            try (var output = Files.newOutputStream(temporary)) {
                properties.store(output, "Fern last main-world player locations");
            }
            try {
                Files.move(temporary, MAIN_WORLD_RETURN_FILE, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, MAIN_WORLD_RETURN_FILE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception error) {
            LOGGER.warn("Could not save Fern main-world return locations", error);
        }
    }
    private boolean isMainWorld(ServerPlayer player) {
        return player.level().dimension().identifier().toString().equals("minecraft:overworld");
    }
    private int showClassStatus(ServerPlayer player) {
        ClassId clazz = classFor(player);
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            String content = clazz != ClassId.NOVICE ? "YOUR CLASS  " + clazz.name()
                    : "Class selection unlocks after three connected Minecraft days. Remaining: "
                    + playerClasses.remainingTicks(player.getUUID()) + " ticks.";
            BedrockFormService.showButtons(player, "CLASS STATUS", content, List.of("CLASS ARENA", "CLOSE"),
                    index -> { if (index == 0) teleportWaypoint(player, "class"); });
            return 1;
        }
        if (clazz != ClassId.NOVICE) { player.sendSystemMessage(Component.literal("§aYour class is §f" + clazz.name() + "§a.")); return 1; }
        long remain = playerClasses.remainingTicks(player.getUUID());
        player.sendSystemMessage(Component.literal("§eClass selection unlocks after three connected Minecraft days. Remaining: §f" + remain + " ticks§e."));
        return 1;
    }
    private int chooseClass(ServerPlayer player, String value) { ClassId chosen; try { chosen = ClassId.valueOf(value.toUpperCase(java.util.Locale.ROOT)); } catch (IllegalArgumentException error) { player.sendSystemMessage(Component.literal("§cUnknown class. Choose HEALER, MINER, MARKSMAN, LUMBER, or CRAFTSMAN.")); return 0; } if (!playerClasses.choose(player, chosen)) { player.sendSystemMessage(Component.literal("§cYou cannot choose that class yet, or you already have a permanent class.")); return 0; } player.sendSystemMessage(Component.literal("§aClass selected: §f" + chosen.name() + "§a. Your three mythic skills are now unlocked.")); ClassWeaponService.grant(player, chosen); showPanel(player); return 1; }
    private int bind(ServerPlayer player, int slot, String skillId) { if (ContentCatalog.routeSkills(classFor(player)).stream().noneMatch(skill -> skill.id().equals(skillId))) { player.sendSystemMessage(Component.literal("§cUnknown skill id.")); return 0; } bindings.computeIfAbsent(player.getUUID(), ignored -> new ConcurrentHashMap<>()).put(slot, skillId); player.sendSystemMessage(Component.literal("§aBound §f" + skillId + " §ato slot §f" + slot + "§a.")); return 1; }
    private int unbind(ServerPlayer player, int slot) { Map<Integer, String> playerBindings = bindings.get(player.getUUID()); if (playerBindings != null) playerBindings.remove(slot); player.sendSystemMessage(Component.literal("§7Cleared skill slot §f" + slot + "§7.")); return 1; }
    private int cast(ServerPlayer player, String skillId) { ClassId clazz = classFor(player); var routeSkills = ContentCatalog.routeSkills(clazz); SkillDefinition skill = routeSkills.stream().filter(candidate -> candidate.id().equals(skillId)).findFirst().orElse(null); if (skill == null) { player.sendSystemMessage(Component.literal("§cThat skill is not available for your class.")); return 0; } skillRuntime.setCooldownReduction(player.getUUID(), progression.cooldownReduction(player.getUUID())); skillRuntime.setManaUsageReduction(player.getUUID(), progression.manaUsageReduction(player.getUUID())); return effects.cast(player, skill, adminPolicy.playerLevel(player), adminPolicy.skillLevel(player)) ? 1 : 0; }
    private int upgrade(ServerPlayer player, String track) { return upgrade(player, track, true); }
    private int upgrade(ServerPlayer player, String track, boolean showResultPanel) {
        PlayerProgressionModifiers.UpgradeType type = switch (track.toLowerCase(java.util.Locale.ROOT)) {
            case "cooldown", "cdr" -> PlayerProgressionModifiers.UpgradeType.COOLDOWN;
            case "mana", "mu", "mana_usage" -> PlayerProgressionModifiers.UpgradeType.MANA;
            case "strength", "power", "s" -> PlayerProgressionModifiers.UpgradeType.STRENGTH;
            default -> null;
        };
        if (type == null) { player.sendSystemMessage(Component.literal("§cChoose cooldown, mana, or strength.")); return 0; }
        if (!progression.spendUpgradePoint(player.getUUID(), type)) {
            player.sendSystemMessage(Component.literal("§cYou need at least 1 upgrade point.")); return 0;
        }
        skillRuntime.setCooldownReduction(player.getUUID(), progression.cooldownReduction(player.getUUID()));
        skillRuntime.setManaUsageReduction(player.getUUID(), progression.manaUsageReduction(player.getUUID()));
        player.sendSystemMessage(Component.literal("§aUpgrade applied. §f" + upgradeSummary(player)));
        if (showResultPanel) showPanel(player);
        return 1;
    }
    private void panelAction(ServerPlayer player, String action) {
        if (action.startsWith("cast:")) {
            cast(player, action.substring(5));
            showPanel(player);
        } else if (action.startsWith("upgrade:")) {
            upgrade(player, action.substring(8), false);
            showUpgradePanel(player);
        } else if (action.equals("open:skills")) {
            showPanel(player);
        } else if (action.equals("open:upgrades")) {
            showUpgradePanel(player);
        } else if (action.equals("open:menu")) {
            BedrockFormService.showMenuPanel(player, next -> panelAction(player, next));
        } else if (action.startsWith("command:")) {
            runBedrockMenuCommand(player, action.substring(8));
        }
    }
    private void showUpgradePanel(ServerPlayer player) {
        BedrockFormService.showUpgradePanel(player, progression.upgradePoints(player.getUUID()),
                progression.cooldownReduction(player.getUUID()), progression.manaUsageReduction(player.getUUID()),
                progression.strengthEnhancement(player.getUUID()), action -> panelAction(player, action));
    }
    private void runBedrockMenuCommand(ServerPlayer player, String command) {
        if (!java.util.Set.of("waypoints", "waypoint dungeon", "quests", "arcana", "class", "fern", "fern return",
                "fern minemas", "fern admin", "leaderboard", "fern music", "craftsman",
                "minemas status", "minemas join", "minemas leaderboard", "minemas rewards",
                "minemas party create", "minemas party accept", "minemas party decline",
                "minemas party leave", "minemas party info").contains(command)
                && !command.matches("minemas party invite [A-Za-z0-9_]{1,16}")) {
            player.sendSystemMessage(Component.literal("§cThat menu action is not available."));
            return;
        }
        MinecraftServer server = player.level().getServer();
        if (server != null) server.execute(() ->
                server.getCommands().performPrefixedCommand(player.createCommandSourceStack(), command));
    }
    private String upgradeSummary(ServerPlayer player) { return "points=" + progression.upgradePoints(player.getUUID()) + " · CDR=" + String.format(java.util.Locale.ROOT, "%.3f", progression.cooldownReduction(player.getUUID())) + " · MU=" + String.format(java.util.Locale.ROOT, "%.3f", progression.manaUsageReduction(player.getUUID())) + " · Strength=" + String.format(java.util.Locale.ROOT, "%.3f", progression.strengthEnhancement(player.getUUID())); }
    private void showUpgradeLines(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("§d§lUPGRADES §8— §fPoints: " + progression.upgradePoints(player.getUUID())));
        player.sendSystemMessage(clickable("§b[ + COOLDOWN ] §7(0.005)", "/skills upgrade cooldown", "1 point = 0.005 cooldown reduction"));
        player.sendSystemMessage(clickable("§a[ + MANA USAGE ] §7(0.007)", "/skills upgrade mana", "1 point = 0.007 mana usage reduction"));
        player.sendSystemMessage(clickable("§c[ + STRENGTH ] §7(0.03)", "/skills upgrade strength", "1 point = 0.03 strength enhancement"));
    }
    private int setManaHud(ServerPlayer player, boolean enabled) {
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID()) && !enabled) {
            settings.put(player.getUUID(), new PlayerSettings(true));
            player.sendSystemMessage(Component.literal("§cThe Fern Status panel is permanent on Bedrock and cannot be hidden."));
            return 1;
        }
        settings.put(player.getUUID(), new PlayerSettings(enabled));
        player.sendSystemMessage(Component.literal(enabled ? "§aMana indicator enabled." : "§7Mana indicator disabled."));
        return 1;
    }
    private void sendLegacyHud(ServerPlayer player) {
        if (BedrockCompatibility.isBedrockPlayer(player.getUUID())) {
            ManaState manaState = skillRuntime.mana(player.getUUID());
            double currentMana = manaState == null ? 100.0 : manaState.current();
            double maximumMana = manaState == null ? 100.0 : manaState.maximum();
            String status = "§bPLAYER / STATUS\n"
                    + "§7CLASS §f" + classFor(player).name() + " §8• §7RANK §f" + adminPolicy.skillLevel(player) + "\n"
                    + "§cHP §f" + healthText(player) + " §c" + statusBar(player.getHealth(), player.getMaxHealth()) + "\n"
                    + "§9MP §f" + manaText(player) + " §9" + statusBar(currentMana, maximumMana) + "\n"
                    + "§bTH §f" + String.format(java.util.Locale.ROOT, "%.0f/100", thirst.value(player.getUUID()))
                    + " §b" + statusBar(thirst.value(player.getUUID()), 100.0);
            player.sendSystemMessage(Component.literal(status), true);
            return;
        }
        player.sendSystemMessage(Component.literal("§c❤ " + healthText(player) + " §b✦ " + manaText(player) + " §3💧 " + thirst.bar(player.getUUID())), true);
    }
    private String statusBar(double current, double maximum) {
        int filled = maximum <= 0.0 ? 0 : (int) Math.round(Math.max(0.0, Math.min(1.0, current / maximum)) * 10.0);
        return "▰".repeat(filled) + "§8" + "▱".repeat(10 - filled);
    }
    private void startCompanionBridge(MinecraftServer server) {
        try {
            companionBridge = new CompanionHttpBridge(this, server);
            LOGGER.info("Forge Solo companion bridge listening on 127.0.0.1:8765; expose it only through an authenticated TLS reverse proxy.");
        } catch (java.io.IOException error) {
            companionBridge = null;
            LOGGER.error("Could not start the Forge Solo companion bridge.", error);
        }
    }

    private int revokeCompanionAccess(ServerPlayer player) {
        if (companionBridge == null) {
            player.sendSystemMessage(Component.literal("§cThe companion bridge is unavailable."));
            return 0;
        }
        companionBridge.revokePlayer(player.getUUID());
        player.sendSystemMessage(Component.literal("§aCompanion sessions revoked. Sign in again in the companion app to reconnect."));
        return 1;
    }

    private int issueCompanionPairing(ServerPlayer player) {
        if (companionBridge == null) {
            player.sendSystemMessage(Component.literal("§cThe companion bridge is unavailable. Ask the server operator to check the server log."));
            return 0;
        }
        String code = companionBridge.issuePairingCode(player);
        player.sendSystemMessage(Component.literal("§bForge Solo companion pairing code: §f" + code
                + " §7(5 minutes, one use). Enter it in the companion app. Keep it private."));
        return 1;
    }

    private ClassId classFor(ServerPlayer player) { ClassId granted = adminPolicy.classFor(player, ClassId.NOVICE); return granted != ClassId.NOVICE ? granted : java.util.Optional.ofNullable(playerClasses.get(player.getUUID())).orElse(ClassId.NOVICE); }
    /**
     * Read-only, structured snapshot for the Android companion bridge.
     * Call only from the server thread; the bridge must never expose this object directly
     * to unauthenticated clients.
     */
    public JsonObject companionSnapshot(ServerPlayer player) {
        UUID id = player.getUUID();
        ManaState manaState = skillRuntime.mana(id);
        double mana = manaState == null ? 100.0 : manaState.current();
        double maxMana = manaState == null ? 100.0 : manaState.maximum();
        ClassId playerClass = classFor(player);
        JsonObject snapshot = new JsonObject();
        snapshot.addProperty("protocol", 1);
        snapshot.addProperty("playerId", id.toString());
        snapshot.addProperty("health", player.getHealth());
        snapshot.addProperty("maxHealth", player.getMaxHealth());
        snapshot.addProperty("mana", mana);
        snapshot.addProperty("maxMana", maxMana);
        snapshot.addProperty("thirst", thirst.value(id));
        snapshot.addProperty("classId", playerClass.name().toLowerCase(java.util.Locale.ROOT));
        snapshot.addProperty("rank", adminPolicy.skillLevel(player));
        snapshot.addProperty("upgradePoints", progression.upgradePoints(id));
        snapshot.addProperty("connected", player.isAlive());
        JsonArray skills = new JsonArray();
        for (SkillDefinition skill : ContentCatalog.routeSkills(playerClass)) {
            JsonObject entry = new JsonObject();
            entry.addProperty("id", skill.id());
            entry.addProperty("name", skill.displayName());
            entry.addProperty("description", skill.description());
            entry.addProperty("manaCost", skill.baseMana());
            entry.addProperty("cooldownSeconds", skill.baseCooldownSeconds());
            skills.add(entry);
        }
        snapshot.add("skills", skills);
        return snapshot;
    }

    /**
     * Narrow action entry point for an authenticated companion session.
     * Only the documented skill, upgrade, movement, combat and allowlisted-command actions are accepted;
     * callers must dispatch on the Minecraft server thread and bind the session to this exact player.
     */
    public boolean companionAction(ServerPlayer player, String action, String target) {
        if (player == null || action == null || target == null || target.length() > 96) return false;
        return switch (action) {
            case "cast" -> {
                if (!target.matches("[a-z0-9_.-]{1,64}")) yield false;
                yield cast(player, target) == 1;
            }
            case "upgrade" -> {
                if (!target.matches("[a-z_]{1,24}")) yield false;
                yield upgrade(player, target, false) == 1;
            }
            case "command" -> companionCommand(player, target);
            case "move" -> companionMove(player, target);
            case "sprint" -> companionToggle(player, target, true);
            case "crouch" -> companionToggle(player, target, false);
            case "attack" -> companionAttack(player);
            case "break" -> companionBreak(player);
            default -> false;
        };
    }

    private boolean companionMove(ServerPlayer player, String input) {
        String[] axes = input.split(",", -1);
        if (axes.length != 2) return false;
        final double strafe;
        final double forward;
        try {
            strafe = Double.parseDouble(axes[0]);
            forward = Double.parseDouble(axes[1]);
        } catch (NumberFormatException error) {
            return false;
        }
        if (!Double.isFinite(strafe) || !Double.isFinite(forward)
                || Math.abs(strafe) > 1.0 || Math.abs(forward) > 1.0) return false;
        double length = Math.sqrt(strafe * strafe + forward * forward);
        double scale = length > 1.0 ? 1.0 / length : 1.0;
        double yaw = Math.toRadians(player.getYRot());
        double x = (-Math.sin(yaw) * forward + Math.cos(yaw) * strafe) * scale;
        double z = (Math.cos(yaw) * forward + Math.sin(yaw) * strafe) * scale;
        Vec3 current = player.getDeltaMovement();
        double speed = player.isSprinting() ? 0.145 : 0.105;
        player.setDeltaMovement(x * speed, current.y, z * speed);
        player.connection.send(new ClientboundSetEntityMotionPacket(player));
        return true;
    }

    private boolean companionToggle(ServerPlayer player, String value, boolean sprint) {
        if (!"0".equals(value) && !"1".equals(value)) return false;
        boolean enabled = "1".equals(value);
        Map<UUID, Long> expiry = sprint ? companionSprintUntil : companionCrouchUntil;
        if (enabled) expiry.put(player.getUUID(), System.currentTimeMillis() + 900L);
        else expiry.remove(player.getUUID());
        if (sprint) player.setSprinting(enabled);
        else player.setShiftKeyDown(enabled);
        return true;
    }

    private void expireCompanionToggles(MinecraftServer server) {
        long now = System.currentTimeMillis();
        companionSprintUntil.entrySet().removeIf(entry -> {
            if (entry.getValue() > now) return false;
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player != null) player.setSprinting(false);
            return true;
        });
        companionCrouchUntil.entrySet().removeIf(entry -> {
            if (entry.getValue() > now) return false;
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player != null) player.setShiftKeyDown(false);
            return true;
        });
    }

    private boolean companionAttack(ServerPlayer player) {
        HitResult hit = player.pick(4.5, 1.0F, false);
        if (!(hit instanceof EntityHitResult entityHit)) return false;
        var target = entityHit.getEntity();
        if (target == player || !target.isAlive() || player.distanceToSqr(target) > 20.25) return false;
        player.attack(target);
        return true;
    }

    private boolean companionBreak(ServerPlayer player) {
        HitResult hit = player.pick(5.0, 1.0F, false);
        if (!(hit instanceof BlockHitResult blockHit)) return false;
        return player.gameMode.destroyBlock(blockHit.getBlockPos());
    }

    /**
     * Execute an allowlisted mod command as the paired player. Brigadier still applies
     * the player's normal command permissions; arbitrary vanilla/admin command roots are rejected.
     */
    private boolean companionCommand(ServerPlayer player, String requested) {
        if (player == null || requested == null || requested.length() > 160) return false;
        String command = requested.trim();
        if (command.startsWith("/")) command = command.substring(1);
        if (!command.matches("[a-z][a-z0-9_]*(?: [A-Za-z0-9_.-]+)*")) return false;
        String root = command.split(" ", 2)[0].toLowerCase(java.util.Locale.ROOT);
        Set<String> allowedRoots = Set.of("fern", "music", "craftsman", "quests",
                "leaderboard", "arcana", "skills", "class", "quality", "waypoints",
                "waypoint", "claims", "forge");
        if (!allowedRoots.contains(root) || command.startsWith("fern companion")) return false;
        MinecraftServer currentServer = player.level().getServer();
        if (currentServer == null) return false;
        try {
            return currentServer.getCommands().getDispatcher()
                    .execute(command, player.createCommandSourceStack()) > 0;
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException error) {
            return false;
        }
    }

    private String hudSnapshot(ServerPlayer player) {
        ManaState state = skillRuntime.mana(player.getUUID());
        double mana = state == null ? 100.0 : state.current();
        double maxMana = state == null ? 100.0 : state.maximum();
        StringBuilder binds = new StringBuilder();
        Map<Integer, String> playerBindings = bindings.getOrDefault(player.getUUID(), Map.of());
        for (int slot = 1; slot <= 18; slot++) {
            if (slot > 1) binds.append(',');
            binds.append(playerBindings.getOrDefault(slot, ""));
        }
        QualityProfile profile = quality.getOrDefault(player.getUUID(), QualityProfile.MEDIUM);
        return String.format(java.util.Locale.ROOT, "1|%.2f|%.2f|%.2f|100.0|%s|%s|%s",
                mana, maxMana, thirst.value(player.getUUID()), classFor(player).name(),
                profile.name().toLowerCase(java.util.Locale.ROOT), binds);
    }
    private String healthText(ServerPlayer player) { return String.format("%.0f/%.0f", player.getHealth(), player.getMaxHealth()); }
    private String manaText(ServerPlayer player) { ManaState state = skillRuntime.mana(player.getUUID()); if (state == null) return "100/100"; return String.format("%.0f/%.0f", state.current(), state.maximum()); }
    private int listQuality(ServerPlayer player) { QualityProfile.describe(player); return 1; }
    private int setQuality(ServerPlayer player, String value) { QualityProfile profile = QualityProfile.parse(value); quality.put(player.getUUID(), profile); QualityProfile.set(player.getUUID(), profile); player.sendSystemMessage(Component.literal("§aVisual quality set to §f" + profile.name().toLowerCase(java.util.Locale.ROOT) + "§a.")); return 1; }
    private int drink(ServerPlayer player) { if (!thirst.drinkWaterBottle(player)) { player.sendSystemMessage(Component.literal("§cHold a water bottle (glass bottle) to drink.")); return 0; } player.sendSystemMessage(Component.literal("§bYou drank water. Thirst restored.")); return 1; }
    private int setDifficulty(ServerPlayer player, String value) {
        String mode = value.toLowerCase(java.util.Locale.ROOT);
        if (!mode.equals("nightmare") && !mode.equals("hard")) {
            player.sendSystemMessage(Component.literal("§cUse /forge difficulty nightmare or /forge difficulty hard."));
            return 0;
        }
        boolean enable = mode.equals("nightmare");
        if (!saveNightmareMode(enable)) {
            player.sendSystemMessage(Component.literal("§cCould not save the Nightmare setting; no change was made."));
            return 0;
        }
        player.level().getServer().setDifficulty(Difficulty.HARD, true);
        difficulty.setEnabled(enable);
        player.sendSystemMessage(Component.literal(enable
                ? "§4NIGHTMARE MODE ENABLED §7— hostile mobs gain Strength II, Speed II and Resistance I. Normal hearts; no Hardcore rules."
                : "§aNightmare Mode disabled. Vanilla difficulty remains Hard."));
        return 1;
    }
    private int showDifficulty(ServerPlayer player) {
        player.sendSystemMessage(Component.literal(difficulty.enabled()
                ? "§4Nightmare Mode: ON §7(Vanilla Hard, normal hearts)."
                : "§eNightmare Mode: OFF §7(Vanilla Hard)."));
        return 1;
    }
    private boolean loadNightmareMode() {
        Path path = Path.of("config", "forge-nightmare-mode.txt");
        try { return Files.exists(path) && Boolean.parseBoolean(Files.readString(path).trim()); }
        catch (Exception error) { LOGGER.warn("Could not read Nightmare mode setting; defaulting to off.", error); return false; }
    }
    private boolean saveNightmareMode(boolean enabled) {
        Path path = Path.of("config", "forge-nightmare-mode.txt");
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, Boolean.toString(enabled));
            return true;
        } catch (Exception error) {
            LOGGER.error("Could not save Nightmare mode setting.", error);
            return false;
        }
    }
    private record PlayerSettings(boolean manaHud) { static PlayerSettings defaults() { return new PlayerSettings(true); } }
    private record PendingClaim(ImmutableClaimsService.Cuboid area, String code, long expiresAtMillis) { }
    private record ReturnPoint(double x, double y, double z, float yaw, float pitch) { }
}
