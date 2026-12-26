package com.forgemagic.fabric;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * Server-authoritative, cross-play Minemas event.
 *
 * All objectives are ordinary block interactions, so Java and Geyser/Floodgate
 * clients use the same server-side path. Stations are configured by an admin
 * with /minemas station <type> <id> <x> <y> <z>.
 */
public final class MinemasFabricEntrypoint implements ModInitializer {
    private static final String DEFAULT_DIMENSION = "minecraft:overworld";
    private static final Path FILE = Path.of("config", "minemas.properties");
    private static final Set<String> TYPES = Set.of(
            "parcel_pickup", "parcel_delivery", "snowglobe", "snowglobe_clue",
            "gingerbread_ingredient", "gingerbread_board",
            "reindeer_checkpoint", "star"
    );

    private final Map<String, Station> stations = new HashMap<>();
    private final Map<UUID, PlayerProgress> players = new HashMap<>();
    private final MinemasParties parties = new MinemasParties();
    private String mainDimension = DEFAULT_DIMENSION;
    private String roundId = UUID.randomUUID().toString();
    private boolean active;
    private boolean paused;
    private long endsAt;
    private long pausedRemainingMillis;
    private int starProgress;
    private MinemasRewardConfig rewardConfig = MinemasRewardConfig.disabled();
    private boolean roundRewardsEnabled;
    private long roundRewardRate;
    private long roundRewardCap;
    private String roundRewardFundingAccount = "system:minemas-treasury";

    @Override
    public void onInitialize() {
        load();
        reloadRewardConfig();
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (active && !paused && Instant.now().toEpochMilli() >= endsAt) finish(server);
        });
        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!(player instanceof ServerPlayer serverPlayer) || hand != InteractionHand.MAIN_HAND) {
                return InteractionResult.PASS;
            }
            if (!active || paused || !mainDimension.equals(world.dimension().identifier().toString())) {
                return InteractionResult.PASS;
            }
            Station station = stations.get(key(world.dimension().identifier().toString(), hit.getBlockPos()));
            if (station == null) return InteractionResult.PASS;
            if (!players.containsKey(serverPlayer.getUUID())) {
                serverPlayer.sendSystemMessage(Component.literal("§eUse /minemas join before participating."));
                return InteractionResult.FAIL;
            }
            if (Instant.now().toEpochMilli() >= endsAt) {
                finish(serverPlayer.level().getServer());
                return InteractionResult.FAIL;
            }
            if (handle(serverPlayer, station)) {
                save();
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.FAIL;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            var root = Commands.literal("minemas")
                    .executes(ctx -> status(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("join")
                            .executes(ctx -> join(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("status")
                            .executes(ctx -> status(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("leaderboard")
                            .executes(ctx -> leaderboard(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("party")
                            .then(Commands.literal("create").executes(ctx -> partyCreate(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("invite").then(Commands.argument("player", StringArgumentType.word())
                                    .executes(ctx -> partyInvite(ctx.getSource().getPlayerOrException(),
                                            StringArgumentType.getString(ctx, "player")))))
                            .then(Commands.literal("accept").executes(ctx -> partyAccept(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("decline").executes(ctx -> partyDecline(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("leave").executes(ctx -> partyLeave(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("transfer").then(Commands.argument("player", StringArgumentType.word())
                                    .executes(ctx -> partyTransfer(ctx.getSource().getPlayerOrException(),
                                            StringArgumentType.getString(ctx, "player")))))
                            .then(Commands.literal("disband").executes(ctx -> partyDisband(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("info").executes(ctx -> partyInfo(ctx.getSource().getPlayerOrException())))
                            .then(Commands.literal("leaderboard").executes(ctx -> partyLeaderboard(ctx.getSource().getPlayerOrException()))));

            var startCommand = Commands.literal("start")
                    .requires(source -> source.isPlayer()
                            && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                    .executes(ctx -> start(ctx.getSource().getServer(), 30))
                    .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 180))
                            .executes(ctx -> start(ctx.getSource().getServer(),
                                    IntegerArgumentType.getInteger(ctx, "minutes"))));
            var stopCommand = Commands.literal("stop")
                    .requires(source -> source.isPlayer()
                            && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                    .executes(ctx -> stop(ctx.getSource().getServer()));
            var pauseCommand = Commands.literal("pause")
                    .requires(source -> source.isPlayer()
                            && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                    .executes(ctx -> pause(ctx.getSource().getServer()));
            var resumeCommand = Commands.literal("resume")
                    .requires(source -> source.isPlayer()
                            && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                    .executes(ctx -> resume(ctx.getSource().getServer()));
            var dimensionCommand = Commands.literal("dimension")
                    .requires(source -> source.isPlayer()
                            && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                    .then(Commands.argument("id", StringArgumentType.word())
                            .executes(ctx -> setDimension(ctx.getSource().getPlayerOrException(),
                                    StringArgumentType.getString(ctx, "id"))));
            var stationZ = Commands.argument("z", IntegerArgumentType.integer())
                    .executes(ctx -> setStation(
                            ctx.getSource().getPlayerOrException(),
                            StringArgumentType.getString(ctx, "type"),
                            StringArgumentType.getString(ctx, "id"),
                            IntegerArgumentType.getInteger(ctx, "x"),
                            IntegerArgumentType.getInteger(ctx, "y"),
                            IntegerArgumentType.getInteger(ctx, "z")));
            var stationY = Commands.argument("y", IntegerArgumentType.integer()).then(stationZ);
            var stationX = Commands.argument("x", IntegerArgumentType.integer()).then(stationY);
            var stationId = Commands.argument("id", StringArgumentType.word()).then(stationX);
            var stationCommand = Commands.literal("station")
                    .requires(source -> source.isPlayer()
                            && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                    .then(Commands.argument("type", StringArgumentType.word()).then(stationId));
            var rewardsCommand = Commands.literal("rewards")
                    .executes(ctx -> rewardStatus(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("reload")
                            .requires(source -> source.isPlayer()
                                    && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                            .executes(ctx -> reloadRewards(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("distribute")
                            .requires(source -> source.isPlayer()
                                    && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                            .executes(ctx -> distributeRewardsCommand(ctx.getSource().getPlayerOrException())))
                    .then(Commands.literal("fund")
                            .requires(source -> source.isPlayer()
                                    && ForgeSoloFabric.isAdmin((ServerPlayer) source.getEntity()))
                            .then(Commands.argument("centavos", IntegerArgumentType.integer(1, 2_000_000_000))
                                    .executes(ctx -> fundRewards(ctx.getSource().getPlayerOrException(),
                                            IntegerArgumentType.getInteger(ctx, "centavos")))));
            root.then(startCommand);
            root.then(stopCommand);
            root.then(pauseCommand);
            root.then(resumeCommand);
            root.then(dimensionCommand);
            root.then(stationCommand);
            root.then(rewardsCommand);
            dispatcher.register(root);
        });
    }

    private boolean handle(ServerPlayer player, Station station) {
        PlayerProgress p = players.computeIfAbsent(player.getUUID(), ignored -> new PlayerProgress());
        p.playerName = player.getName().getString();
        int previousScore = p.score;
        switch (station.type()) {
            case "parcel_pickup" -> {
                if (!p.activities.collectParcel(station.id())) return false;
                p.parcels = p.activities.totalParcels();
                tell(player, "Parcel collected", "Deliver it to the matching route stall: " + station.id() + ".");
            }
            case "parcel_delivery" -> {
                if (!p.activities.deliverParcel(station.id())) return false;
                p.parcels = p.activities.totalParcels();
                p.deliveries++;
                p.tokens++;
                p.score += 10;
                tell(player, "Parcel delivered!", "+10 points and 1 Minemas light token.");
            }
            case "snowglobe_clue" -> {
                String clue = switch (station.id()) {
                    case "plaza" -> "Search around the grand Christmas tree plaza.";
                    case "forest" -> "Follow the lantern trail through the snowy forest.";
                    case "station" -> "Search the train platform and nearby snowdrifts.";
                    case "palace" -> "Explore the frozen approach to the ice palace.";
                    default -> null;
                };
                if (clue == null || !p.clueAreas.add(station.id())) return false;
                tell(player, "Snowglobe clue discovered", clue);
            }
            case "snowglobe" -> {
                int separator = station.id().indexOf('_');
                String area = separator > 0 ? station.id().substring(0, separator) : "";
                if (Set.of("plaza", "forest", "station", "palace").contains(area)
                        && !p.clueAreas.contains(area)) {
                    tell(player, "A clue is missing", "Find the " + area + " clue station first.");
                    return false;
                }
                if (!p.snowglobes.add(station.id())) return false;
                p.tokens++;
                p.score += 10;
                tell(player, "Snowglobe discovered!", "+10 points and 1 light token.");
            }
            case "gingerbread_ingredient" -> {
                if (!p.activities.addIngredient(station.id())) return false;
                p.ingredients = p.activities.totalIngredients();
                tell(player, "Ingredient gathered", "Collected " + station.id()
                        + ". Recipes: house, cookie, star.");
            }
            case "gingerbread_board" -> {
                if (!p.activities.craft(station.id())) return false;
                p.ingredients = p.activities.totalIngredients();
                p.workshopBuilds++;
                p.tokens++;
                int points = switch (station.id()) {
                    case "house" -> 25;
                    case "cookie" -> 15;
                    case "star" -> 20;
                    default -> 0;
                };
                p.score += points;
                tell(player, "Gingerbread " + station.id() + " completed!",
                        "+" + points + " points and 1 light token.");
            }
            case "reindeer_checkpoint" -> {
                int checkpoint;
                try { checkpoint = Integer.parseInt(station.id()); }
                catch (NumberFormatException ignored) { return false; }
                if (checkpoint < 1 || checkpoint > 3 || checkpoint != p.nextCheckpoint) return false;
                long now = Instant.now().toEpochMilli();
                if (checkpoint == 1) {
                    p.rallyStartedAt = now;
                } else if (p.rallyStartedAt <= 0 || now - p.rallyStartedAt > 10 * 60_000L) {
                    p.nextCheckpoint = 1;
                    p.rallyStartedAt = 0;
                    tell(player, "Reindeer route expired", "Restart at checkpoint 1. Routes have a 10-minute limit.");
                    return true;
                }
                p.nextCheckpoint++;
                p.score += 5;
                if (checkpoint == 3) {
                    long elapsed = Math.max(1, now - p.rallyStartedAt);
                    p.bestRallyMillis = p.bestRallyMillis == 0 ? elapsed : Math.min(p.bestRallyMillis, elapsed);
                    int speedBonus = elapsed <= 60_000L ? 20 : elapsed <= 120_000L ? 10 : 0;
                    p.score += speedBonus;
                    p.nextCheckpoint = 1;
                    p.rallyStartedAt = 0;
                    p.rallies++;
                    p.tokens++;
                    tell(player, "Reindeer route complete!",
                            "+" + (5 + speedBonus) + " points, 1 light token, time " + (elapsed / 1000) + "s.");
                } else {
                    tell(player, "Checkpoint " + checkpoint + " cleared",
                            "Continue to checkpoint " + (checkpoint + 1) + ". Finish within 10 minutes.");
                }
            }
            case "star" -> {
                if (p.tokens < 1) return false;
                p.tokens--;
                p.starContributions++;
                p.score += 2;
                starProgress++;
                int milestone = starProgress == 25 ? 25 : starProgress == 100 ? 100
                        : starProgress == 250 ? 250 : 0;
                if (milestone > 0) {
                    announce(player.level().getServer(), "STAR OF MINEMAS",
                            "The community has contributed " + milestone + " lights!");
                }
                tell(player, "Light contributed!", "Community total: " + starProgress + " lights.");
            }
            default -> { return false; }
        }
        parties.addScore(player.getUUID(), p.score - previousScore);
        return true;
    }

    private int start(MinecraftServer server, int minutes) {
        if (!distributeRewards(server)) {
            ForgeSoloFabric.LOGGER.warn("Minemas cannot start a new round while previous round rewards remain unpaid.");
            return 0;
        }
        reloadRewardConfig();
        roundRewardsEnabled = rewardConfig.enabled();
        roundRewardRate = rewardConfig.centavosPerPoint();
        roundRewardCap = rewardConfig.maxCentavosPerPlayer();
        roundRewardFundingAccount = rewardConfig.fundingAccount();
        active = true;
        paused = false;
        pausedRemainingMillis = 0;
        roundId = UUID.randomUUID().toString();
        endsAt = Instant.now().toEpochMilli() + minutes * 60_000L;
        players.clear();
        parties.resetScores();
        starProgress = 0;
        save();
        announce(server, "MINEMAS", "The five festive challenges are now open!");
        return 1;
    }

    private int stop(MinecraftServer server) {
        active = false;
        paused = false;
        pausedRemainingMillis = 0;
        save();
        distributeRewards(server);
        announce(server, "MINEMAS", "This event round has ended. Thank you for participating!");
        return 1;
    }

    private int pause(MinecraftServer server) {
        if (!active || paused) return 0;
        long remaining = endsAt - Instant.now().toEpochMilli();
        if (remaining <= 0) {
            finish(server);
            return 0;
        }
        pausedRemainingMillis = remaining;
        paused = true;
        save();
        announce(server, "MINEMAS", "The event is paused by an administrator.");
        return 1;
    }

    private int resume(MinecraftServer server) {
        if (!active || !paused) return 0;
        if (pausedRemainingMillis <= 0) {
            finish(server);
            return 0;
        }
        endsAt = Instant.now().toEpochMilli() + pausedRemainingMillis;
        pausedRemainingMillis = 0;
        paused = false;
        save();
        announce(server, "MINEMAS", "The event has resumed. Good luck!");
        return 1;
    }

    private void finish(MinecraftServer server) {
        if (!active) return;
        active = false;
        paused = false;
        pausedRemainingMillis = 0;
        save();
        distributeRewards(server);
        announce(server, "MINEMAS", "Round complete! Check /minemas leaderboard.");
    }

    private void reloadRewardConfig() {
        try {
            rewardConfig = MinemasRewardConfig.load(Path.of("config", "minemas-rewards.properties"));
        } catch (Exception error) {
            rewardConfig = MinemasRewardConfig.disabled();
            ForgeSoloFabric.LOGGER.error("Minemas rewards config could not be loaded; rewards are disabled.", error);
        }
    }

    private int rewardStatus(ServerPlayer player) {
        player.sendSystemMessage(Component.literal("§6Minemas rewards §8| §fCurrent round: "
                + (roundRewardsEnabled ? "enabled" : "disabled")));
        player.sendSystemMessage(Component.literal("§7Current round rate: §f" + roundRewardRate
                + " centavos/point §8| §7Player cap: §f" + roundRewardCap + " centavos"));
        player.sendSystemMessage(Component.literal("§7Current round treasury: §f" + roundRewardFundingAccount));
        player.sendSystemMessage(Component.literal("§7Next-round config: §f"
                + (rewardConfig.enabled() ? "enabled" : "disabled")
                + " §8| §7Rate: §f" + rewardConfig.centavosPerPoint()
                + " §8| §7Cap: §f" + rewardConfig.maxCentavosPerPlayer()));
        TomatLedger ledger = TomatEconomyEntrypoint.currentLedger();
        if (ledger != null && ForgeSoloFabric.isAdmin(player)) player.sendSystemMessage(Component.literal("§7Treasury "
                + rewardConfig.fundingAccount() + ": §f" + TomatMoney.format(ledger.balance(rewardConfig.fundingAccount()))));
        player.sendSystemMessage(Component.literal("§7Admins: edit config/minemas-rewards.properties, then run /minemas rewards reload."));
        return 1;
    }

    private int reloadRewards(ServerPlayer player) {
        reloadRewardConfig();
        player.sendSystemMessage(Component.literal("§aMinemas reward config reloaded for the next round."));
        return rewardStatus(player);
    }

    private int distributeRewardsCommand(ServerPlayer admin) {
        if (active) {
            admin.sendSystemMessage(Component.literal("§cEnd the active round before distributing its rewards."));
            return 0;
        }
        boolean complete = distributeRewards(admin.level().getServer());
        admin.sendSystemMessage(Component.literal(complete
                ? "§aMinemas reward distribution is complete."
                : "§eSome rewards remain unpaid; check the server log and retry this command."));
        return complete ? 1 : 0;
    }

    private int fundRewards(ServerPlayer admin, int centavos) {
        TomatLedger ledger = TomatEconomyEntrypoint.currentLedger();
        String treasury = rewardConfig.fundingAccount();
        if (ledger == null || treasury == null || treasury.isBlank()) {
            admin.sendSystemMessage(Component.literal("§cTomat ledger or reward treasury is unavailable."));
            return 0;
        }
        String key = "minemas:treasury-fund:" + UUID.randomUUID();
        boolean funded = ledger.transfer(key, "MINEMAS_TREASURY_FUNDING",
                Map.of(TomatLedger.account(admin.getUUID()), (long) centavos),
                Map.of(treasury, (long) centavos));
        if (!funded) {
            admin.sendSystemMessage(Component.literal("§cTreasury funding failed. Check your Tomat balance."));
            return 0;
        }
        admin.sendSystemMessage(Component.literal("§aTransferred " + TomatMoney.format(centavos)
                + " from your wallet to the Minemas reward treasury."));
        return 1;
    }

    private boolean distributeRewards(MinecraftServer server) {
        if (!roundRewardsEnabled) return true;
        if (roundRewardFundingAccount == null || !roundRewardFundingAccount.matches("system:[a-z0-9_-]{1,64}")) {
            ForgeSoloFabric.LOGGER.error("Minemas reward treasury is invalid; payout deferred for safety.");
            return false;
        }
        MinemasRewardConfig roundConfig = new MinemasRewardConfig(true, roundRewardRate, roundRewardCap, roundRewardFundingAccount);
        Map<UUID, Integer> scores = new HashMap<>();
        players.forEach((uuid, progress) -> scores.put(uuid, progress.score));
        if (scores.values().stream().noneMatch(score -> roundConfig.amountForScore(score) > 0)) return true;

        TomatLedger ledger = TomatEconomyEntrypoint.currentLedger();
        if (ledger == null) {
            ForgeSoloFabric.LOGGER.warn("Minemas rewards are enabled but the Tomat ledger is not ready; payout deferred.");
            return false;
        }
        MinemasRewardPayout.Distribution distribution =
                MinemasRewardPayout.distribute(ledger, roundId, scores, roundConfig);
        distribution.failed().forEach(uuid -> ForgeSoloFabric.LOGGER.error(
                "Minemas reward payout failed for player {} in round {}", uuid, roundId));
        distribution.paid().forEach((uuid, amount) -> {
            ServerPlayer online = server.getPlayerList().getPlayer(uuid);
            if (online != null) {
                online.sendSystemMessage(Component.literal("§6Minemas reward: §f"
                        + TomatMoney.format(amount) + " §7for this round."));
            }
        });
        return distribution.failed().isEmpty();
    }

    private int join(ServerPlayer player) {
        if (!active || paused || Instant.now().toEpochMilli() >= endsAt) {
            player.sendSystemMessage(Component.literal("§cMinemas is not currently accepting participants."));
            return 0;
        }
        if (!mainDimension.equals(player.level().dimension().identifier().toString())) {
            player.sendSystemMessage(Component.literal("§cMinemas activities are only available in the Main World."));
            return 0;
        }
        PlayerProgress progress = players.computeIfAbsent(player.getUUID(), ignored -> new PlayerProgress());
        progress.playerName = player.getName().getString();
        save();
        player.sendSystemMessage(Component.literal("§aYou joined Minemas! Find the event stations around the Main World."));
        return 1;
    }

    private int status(ServerPlayer player) {
        PlayerProgress p = players.get(player.getUUID());
        player.sendSystemMessage(Component.literal(active
                ? (paused
                    ? "§b§lMINEMAS §8| §ePaused §8| §f" + Math.max(0, pausedRemainingMillis / 60_000) + " min remaining"
                    : "§b§lMINEMAS §8| §aActive §8| §f" + Math.max(0, (endsAt - Instant.now().toEpochMilli()) / 60_000) + " min remaining")
                : "§b§lMINEMAS §8| §7Inactive"));
        player.sendSystemMessage(Component.literal("§6Community Star: §f" + starProgress + " §8/ §f250 lights"));
        if (p != null) {
            player.sendSystemMessage(Component.literal("§7Score: §f" + p.score
                    + " §8| §7Deliveries: §f" + p.deliveries + " §8| §7Snowglobes: §f" + p.snowglobes.size()));
            player.sendSystemMessage(Component.literal("§7Parcels carried: §f" + p.parcels
                    + " §8| §7Ingredients: §f" + p.ingredients + " §8| §7Light tokens: §f" + p.tokens));
        } else {
            player.sendSystemMessage(Component.literal("§7You are not enrolled in this round. Use §f/minemas join§7."));
        }
        player.sendSystemMessage(Component.literal("§7" + parties.describe(player.getUUID())));
        return 1;
    }

    private int partyCreate(ServerPlayer player) {
        if (!active || paused || !mainDimension.equals(player.level().dimension().identifier().toString())
                || !players.containsKey(player.getUUID())) {
            partyReply(player, "Join Minemas in the Main World before creating a party.");
            return 0;
        }
        partyReply(player, parties.create(player.getUUID(), player.getName().getString()));
        save();
        return 1;
    }

    private int partyInvite(ServerPlayer owner, String targetName) {
        if (!active || paused) {
            partyReply(owner, "Invitations are only available during an active Minemas round.");
            return 0;
        }
        ServerPlayer target = owner.level().getServer().getPlayerList().getPlayerByName(targetName);
        if (target == null || !mainDimension.equals(target.level().dimension().identifier().toString())
                || !players.containsKey(target.getUUID())) {
            partyReply(owner, "That player must be online, in the Main World, and enrolled in Minemas.");
            return 0;
        }
        String result = parties.invite(owner.getUUID(), target.getUUID(),
                target.getName().getString(), Instant.now().toEpochMilli());
        partyReply(owner, result);
        if (result.startsWith("Invitation sent")) {
            target.sendSystemMessage(Component.literal("§bYou received a Minemas party invitation. Use /minemas party accept or /minemas party decline."));
        }
        save();
        return result.startsWith("Invitation sent") ? 1 : 0;
    }

    private int partyAccept(ServerPlayer player) {
        if (!active || paused || !mainDimension.equals(player.level().dimension().identifier().toString())
                || !players.containsKey(player.getUUID())) {
            partyReply(player, "Join Minemas in the Main World before accepting a party invitation.");
            return 0;
        }
        partyReply(player, parties.accept(player.getUUID(), player.getName().getString(), Instant.now().toEpochMilli()));
        save();
        return 1;
    }

    private int partyDecline(ServerPlayer player) {
        partyReply(player, parties.decline(player.getUUID()));
        return 1;
    }

    private int partyLeave(ServerPlayer player) {
        partyReply(player, parties.leave(player.getUUID()));
        save();
        return 1;
    }

    private int partyTransfer(ServerPlayer owner, String targetName) {
        ServerPlayer target = owner.level().getServer().getPlayerList().getPlayerByName(targetName);
        if (target == null) {
            partyReply(owner, "That player must be online.");
            return 0;
        }
        String result = parties.transfer(owner.getUUID(), target.getUUID());
        partyReply(owner, result);
        save();
        return result.startsWith("Party ownership") ? 1 : 0;
    }

    private int partyDisband(ServerPlayer owner) {
        partyReply(owner, parties.disband(owner.getUUID()));
        save();
        return 1;
    }

    private int partyInfo(ServerPlayer player) {
        partyReply(player, parties.describe(player.getUUID()));
        return 1;
    }

    private int partyLeaderboard(ServerPlayer viewer) {
        List<String> lines = parties.leaderboard();
        viewer.sendSystemMessage(Component.literal("§b§lMINEMAS PARTY LEADERBOARD"));
        if (lines.isEmpty()) viewer.sendSystemMessage(Component.literal("§7No parties have scored yet."));
        for (String line : lines) viewer.sendSystemMessage(Component.literal("§e" + line));
        return 1;
    }

    private void partyReply(ServerPlayer player, String message) {
        player.sendSystemMessage(Component.literal("§b[Minemas Party] §f" + message));
    }

    private int leaderboard(ServerPlayer viewer) {
        players.entrySet().stream()
                .sorted((a, b) -> Integer.compare(b.getValue().score, a.getValue().score))
                .limit(10)
                .forEach(entry -> {
                    ServerPlayer online = viewer.level().getServer().getPlayerList().getPlayer(entry.getKey());
                    String name = online != null ? online.getName().getString()
                            : entry.getValue().playerName;
                    if (name == null || name.isBlank()) name = entry.getKey().toString().substring(0, 8);
                    viewer.sendSystemMessage(Component.literal("§e" + name
                            + " §8— §f" + entry.getValue().score + " points"));
                });
        return 1;
    }

    private int setDimension(ServerPlayer player, String dimension) {
        if (!dimension.contains(":")) {
            player.sendSystemMessage(Component.literal("§cUse a namespaced dimension ID, e.g. minecraft:overworld."));
            return 0;
        }
        mainDimension = dimension;
        save();
        player.sendSystemMessage(Component.literal("§aMinemas Main World set to " + dimension));
        return 1;
    }

    private int setStation(ServerPlayer player, String type, String id, int x, int y, int z) {
        if (!TYPES.contains(type)) {
            player.sendSystemMessage(Component.literal("§cUnknown station type. Valid: " + String.join(", ", TYPES)));
            return 0;
        }
        String dimension = player.level().dimension().identifier().toString();
        if (!dimension.equals(mainDimension)) {
            player.sendSystemMessage(Component.literal("§cConfigure Minemas stations while standing in the Main World."));
            return 0;
        }
        stations.put(key(dimension, new BlockPos(x, y, z)), new Station(type, id, x, y, z, dimension));
        save();
        player.sendSystemMessage(Component.literal("§aMinemas station set: " + type + " " + id + " at " + x + " " + y + " " + z));
        return 1;
    }

    private void announce(MinecraftServer server, String title, String subtitle) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            player.connection.send(new ClientboundSetTitleTextPacket(Component.literal("§b§l" + title)));
            player.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal("§f" + subtitle)));
        }
    }

    private void tell(ServerPlayer player, String title, String subtitle) {
        player.sendSystemMessage(Component.literal("§b" + title + " §8— §f" + subtitle));
    }

    private static String key(String dimension, BlockPos pos) {
        return dimension + "|" + pos.getX() + "|" + pos.getY() + "|" + pos.getZ();
    }

    private void save() {
        try {
            Files.createDirectories(FILE.getParent());
            Properties p = new Properties();
            p.setProperty("dimension", mainDimension);
            p.setProperty("round", roundId);
            p.setProperty("active", Boolean.toString(active));
            p.setProperty("paused", Boolean.toString(paused));
            p.setProperty("endsAt", Long.toString(endsAt));
            p.setProperty("pausedRemainingMillis", Long.toString(pausedRemainingMillis));
            p.setProperty("starProgress", Integer.toString(starProgress));
            p.setProperty("roundRewardsEnabled", Boolean.toString(roundRewardsEnabled));
            p.setProperty("roundRewardRate", Long.toString(roundRewardRate));
            p.setProperty("roundRewardCap", Long.toString(roundRewardCap));
            p.setProperty("roundRewardFundingAccount", roundRewardFundingAccount);
            parties.saveTo(p);
            for (Station s : stations.values()) {
                p.setProperty("station." + s.dimension() + "|" + s.x() + "|" + s.y() + "|" + s.z(),
                        s.type() + "," + s.id());
            }
            for (Map.Entry<UUID, PlayerProgress> entry : players.entrySet()) {
                PlayerProgress v = entry.getValue();
                String prefix = "player." + entry.getKey() + ".";
                p.setProperty(prefix + "stats", v.score + "," + v.parcels + "," + v.deliveries + ","
                        + v.ingredients + "," + v.workshopBuilds + "," + v.nextCheckpoint + ","
                        + v.rallies + "," + v.tokens + "," + v.starContributions + ","
                        + v.rallyStartedAt + "," + v.bestRallyMillis);
                p.setProperty(prefix + "name", v.playerName == null ? "" : v.playerName);
                p.setProperty(prefix + "snowglobes", String.join(";", v.snowglobes));
                p.setProperty(prefix + "clues", String.join(";", v.clueAreas));
                v.activities.save(p, prefix + "activity.");
            }
            Path tmp = FILE.resolveSibling(FILE.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(tmp)) { p.store(out, "Minemas cross-play event state"); }
            try { Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception error) {
            ForgeSoloFabric.LOGGER.error("Could not persist Minemas state", error);
        }
    }

    private void load() {
        if (!Files.exists(FILE)) return;
        try (InputStream in = Files.newInputStream(FILE)) {
            Properties p = new Properties();
            p.load(in);
            mainDimension = p.getProperty("dimension", DEFAULT_DIMENSION);
            roundId = p.getProperty("round", roundId);
            active = Boolean.parseBoolean(p.getProperty("active", "false"));
            paused = Boolean.parseBoolean(p.getProperty("paused", "false"));
            endsAt = Long.parseLong(p.getProperty("endsAt", "0"));
            pausedRemainingMillis = Long.parseLong(p.getProperty("pausedRemainingMillis", "0"));
            starProgress = Integer.parseInt(p.getProperty("starProgress", "0"));
            roundRewardsEnabled = Boolean.parseBoolean(p.getProperty("roundRewardsEnabled", "false"));
            roundRewardRate = Long.parseLong(p.getProperty("roundRewardRate", "0"));
            roundRewardCap = Long.parseLong(p.getProperty("roundRewardCap", "0"));
            roundRewardFundingAccount = p.getProperty("roundRewardFundingAccount", "system:minemas-treasury");
            parties.loadFrom(p);
            if (active && !paused && Instant.now().toEpochMilli() >= endsAt) active = false;
            for (String name : p.stringPropertyNames()) {
                if (name.startsWith("station.")) {
                    String[] coords = name.substring("station.".length()).split("\\|");
                    String[] values = p.getProperty(name, "").split(",", 2);
                    if (coords.length == 4 && values.length == 2) {
                        stations.put(name.substring("station.".length()), new Station(
                                values[0], values[1], Integer.parseInt(coords[1]),
                                Integer.parseInt(coords[2]), Integer.parseInt(coords[3]), coords[0]));
                    }
                }
                if (name.startsWith("player.") && name.endsWith(".stats")) {
                    UUID id = UUID.fromString(name.substring(7, name.length() - 6));
                    String[] v = p.getProperty(name, "").split(",");
                    if (v.length == 9 || v.length == 11) {
                        PlayerProgress state = players.computeIfAbsent(id, ignored -> new PlayerProgress());
                        state.score = Integer.parseInt(v[0]); state.parcels = Integer.parseInt(v[1]);
                        state.deliveries = Integer.parseInt(v[2]); state.ingredients = Integer.parseInt(v[3]);
                        state.workshopBuilds = Integer.parseInt(v[4]); state.nextCheckpoint = Integer.parseInt(v[5]);
                        state.rallies = Integer.parseInt(v[6]); state.tokens = Integer.parseInt(v[7]);
                        state.starContributions = Integer.parseInt(v[8]);
                        if (v.length == 11) {
                            state.rallyStartedAt = Long.parseLong(v[9]);
                            state.bestRallyMillis = Long.parseLong(v[10]);
                        }
                    }
                }
                if (name.startsWith("player.") && name.endsWith(".name")) {
                    UUID id = UUID.fromString(name.substring(7, name.length() - 5));
                    PlayerProgress state = players.computeIfAbsent(id, ignored -> new PlayerProgress());
                    state.playerName = p.getProperty(name, "");
                    state.activities.load(p, "player." + id + ".activity.");
                }
                if (name.startsWith("player.") && name.endsWith(".clues")) {
                    UUID id = UUID.fromString(name.substring(7, name.length() - 6));
                    PlayerProgress state = players.computeIfAbsent(id, ignored -> new PlayerProgress());
                    String raw = p.getProperty(name, "");
                    if (!raw.isBlank()) for (String clue : raw.split(";")) {
                        if (Set.of("plaza", "forest", "station", "palace").contains(clue)) state.clueAreas.add(clue);
                    }
                }
                if (name.startsWith("player.") && name.endsWith(".snowglobes")) {
                    UUID id = UUID.fromString(name.substring(7, name.length() - 11));
                    PlayerProgress state = players.computeIfAbsent(id, ignored -> new PlayerProgress());
                    String raw = p.getProperty(name, "");
                    if (!raw.isBlank()) {
                        for (String globe : raw.split(";")) {
                            if (!globe.isBlank()) state.snowglobes.add(globe);
                        }
                    }
                }
            }
            for (PlayerProgress state : players.values()) {
                state.parcels = state.activities.totalParcels();
                state.ingredients = state.activities.totalIngredients();
            }
        } catch (Exception error) {
            ForgeSoloFabric.LOGGER.error("Could not load Minemas state; event is disabled for safety.", error);
            active = false;
        }
    }

    private record Station(String type, String id, int x, int y, int z, String dimension) { }

    private static final class PlayerProgress {
        String playerName = "";
        int score;
        int parcels;
        int deliveries;
        int ingredients;
        int workshopBuilds;
        int nextCheckpoint = 1;
        int rallies;
        int tokens;
        int starContributions;
        long rallyStartedAt;
        long bestRallyMillis;
        final Set<String> snowglobes = new HashSet<>();
        final Set<String> clueAreas = new HashSet<>();
        final MinemasActivityProgress activities = new MinemasActivityProgress();
    }
}
