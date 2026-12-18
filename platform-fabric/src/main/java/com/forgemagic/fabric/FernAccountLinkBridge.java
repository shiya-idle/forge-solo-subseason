package com.forgemagic.fabric;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.regex.Pattern;

/** Server-side, authenticated bridge for Forge Holdings Minecraft account linking. Bedrock uses Floodgate's canonical synthetic UUID and live XUID. */
public final class FernAccountLinkBridge implements DedicatedServerModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("fern-account-link");
    private static final Path CONFIG_PATH = Path.of("config", "fern-account-bridge.properties");
    private static final Pattern CHALLENGE = Pattern.compile("FH-[A-F0-9]{12}");
    private static final Pattern JAVA_NAME = Pattern.compile("[A-Za-z0-9_]{3,16}");
    private static final Pattern BEDROCK_NAME = Pattern.compile("[A-Za-z0-9_ ]{1,16}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(4))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    public void onInitializeServer() {
        BridgeConfig loaded = loadConfig();
        if (!loaded.enabled()) {
            LOGGER.info("Forge Holdings account-link bridge is disabled. Configure {} only after the website is ready.", CONFIG_PATH);
        } else if (loaded.secret().length() < 32 || !validEndpoint(loaded.endpoint())) {
            LOGGER.error("Forge Holdings account-link bridge is enabled but its endpoint or secret is invalid; linking remains disabled.");
            loaded = new BridgeConfig(false, loaded.endpoint(), "");
        } else {
            LOGGER.info("Forge Holdings account-link bridge loaded; secure callbacks are enabled.");
        }
        final BridgeConfig config = loaded;
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(Commands.literal("fern")
                        .then(Commands.literal("link")
                                .then(Commands.argument("challenge", StringArgumentType.word())
                                        .executes(context -> link(
                                                context.getSource().getPlayerOrException(),
                                                context.getSource().getServer(),
                                                StringArgumentType.getString(context, "challenge"),
                                                config))))));
    }

    private static int link(ServerPlayer player, MinecraftServer server, String suppliedChallenge, BridgeConfig config) {
        String challenge = suppliedChallenge.toUpperCase(java.util.Locale.ROOT);
        if (!CHALLENGE.matcher(challenge).matches()) {
            player.sendSystemMessage(Component.literal("§cThat Forge Holdings link code is invalid. Generate a new code in the website portal."));
            return 0;
        }
        if (!config.enabled() || config.secret().length() < 32 || !validEndpoint(config.endpoint())) {
            player.sendSystemMessage(Component.literal("§cWebsite account linking is not enabled on this server yet."));
            return 0;
        }

        final Identity identity;
        try {
            identity = resolveIdentity(player);
        } catch (Exception exception) {
            LOGGER.warn("Could not resolve the authenticated Minecraft identity for account linking.");
            player.sendSystemMessage(Component.literal("§cYour Minecraft identity could not be verified. Confirm Floodgate is running for Bedrock, then try again."));
            return 0;
        }
        if (identity.edition().equals("java") && !JAVA_NAME.matcher(identity.gamertag()).matches()) {
            player.sendSystemMessage(Component.literal("§cThe server returned an invalid Java profile name. Linking was cancelled."));
            return 0;
        }
        if (identity.edition().equals("bedrock") && !BEDROCK_NAME.matcher(identity.gamertag()).matches()) {
            player.sendSystemMessage(Component.literal("§cFloodgate returned an invalid Bedrock Gamertag. Linking was cancelled."));
            return 0;
        }

        String body = "{\"challenge\":\"" + jsonEscape(challenge)
                + "\",\"edition\":\"" + identity.edition()
                + "\",\"gamertag\":\"" + jsonEscape(identity.gamertag())
                + "\",\"uuid\":\"" + identity.uuid().replace("-", "").toLowerCase(java.util.Locale.ROOT) + "\""
                + (identity.xuidHex() == null ? "" : ",\"xuid\":\"" + identity.xuidHex() + "\"") + "}";
        String timestamp = Long.toString(System.currentTimeMillis() / 1000L);
        byte[] nonceBytes = new byte[24];
        RANDOM.nextBytes(nonceBytes);
        String nonce = Base64.getUrlEncoder().withoutPadding().encodeToString(nonceBytes);
        String path = "/api.php?action=server-verify";
        String signature;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(config.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String signed = timestamp + "." + nonce + ".POST." + path + "." + body;
            signature = HexFormat.of().formatHex(mac.doFinal(signed.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            LOGGER.error("Unable to create the Forge Holdings bridge signature.");
            player.sendSystemMessage(Component.literal("§cThe secure account-link request could not be prepared."));
            return 0;
        }

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(config.endpoint()))
                    .timeout(Duration.ofSeconds(8))
                    .header("Accept", "application/json")
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("X-Fern-Timestamp", timestamp)
                    .header("X-Fern-Nonce", nonce)
                    .header("X-Fern-Signature", signature)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
        } catch (Exception exception) {
            player.sendSystemMessage(Component.literal("§cThe Forge Holdings verification endpoint is invalid."));
            return 0;
        }

        player.sendSystemMessage(Component.literal("§eVerifying your Minecraft identity with Forge Holdings..."));
        HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .whenComplete((response, failure) -> server.execute(() -> {
                    if (failure != null) {
                        LOGGER.warn("Forge Holdings account verification request failed: {}", failure.getClass().getSimpleName());
                        player.sendSystemMessage(Component.literal("§cForge Holdings could not be reached. Your code was not approved; generate a fresh code and retry."));
                        return;
                    }
                    if (response.statusCode() >= 200 && response.statusCode() < 300
                            && response.body() != null && response.body().contains("\"approved\":true")) {
                        player.sendSystemMessage(Component.literal("§aYour " + identity.edition().toUpperCase(java.util.Locale.ROOT)
                                + " identity is verified and has been added to the Forge Holdings allowlist."));
                    } else {
                        LOGGER.warn("Forge Holdings account verification was rejected with HTTP {}.", response.statusCode());
                        player.sendSystemMessage(Component.literal("§cForge Holdings rejected this link code. Refresh the portal, generate a new code, and try again."));
                    }
                }));
        return 1;
    }

    private static Identity resolveIdentity(ServerPlayer player) throws Exception {
        UUID uuid = player.getUUID();
        String javaName = player.getGameProfile().name();
        try {
            Class<?> apiType = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object api = apiType.getMethod("getInstance").invoke(null);
            boolean isFloodgatePlayer = (Boolean) apiType.getMethod("isFloodgatePlayer", UUID.class).invoke(api, uuid);
            if (isFloodgatePlayer) {
                Object floodgatePlayer = apiType.getMethod("getPlayer", UUID.class).invoke(api, uuid);
                if (floodgatePlayer instanceof Optional<?> optional) floodgatePlayer = optional.orElse(null);
                if (floodgatePlayer == null) throw new IllegalStateException("Floodgate marked the player but returned no identity");
                String gamertag = String.valueOf(floodgatePlayer.getClass().getMethod("getUsername").invoke(floodgatePlayer));
                String xuidDecimal = String.valueOf(floodgatePlayer.getClass().getMethod("getXuid").invoke(floodgatePlayer));
                UUID floodgateUuid = (UUID) floodgatePlayer.getClass().getMethod("getJavaUniqueId").invoke(floodgatePlayer);
                BigInteger xuid = new BigInteger(xuidDecimal);
                if (xuid.signum() < 0 || xuid.bitLength() > 64) throw new IllegalArgumentException("Invalid Floodgate XUID");
                String xuidHex = String.format(java.util.Locale.ROOT, "%016x", xuid);
                return new Identity("bedrock", gamertag, floodgateUuid.toString(), xuidHex);
            }
        } catch (ClassNotFoundException ignored) {
            // Floodgate is optional for Java-only servers; Bedrock linking requires Floodgate.
        }
        return new Identity("java", javaName, uuid.toString(), null);
    }

    private static BridgeConfig loadConfig() {
        Properties properties = new Properties();
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            if (!Files.exists(CONFIG_PATH)) {
                properties.setProperty("enabled", "false");
                properties.setProperty("endpoint", "https://forgeholdings.name/api.php?action=server-verify");
                properties.setProperty("secret", "");
                try (var output = Files.newOutputStream(CONFIG_PATH)) {
                    properties.store(output, "Forge Holdings account-link bridge. Keep this file private; never commit the secret.");
                }
            }
            try (var input = Files.newInputStream(CONFIG_PATH)) {
                properties.load(input);
            }
        } catch (Exception exception) {
            LOGGER.error("Unable to load the Forge Holdings account-link configuration.");
            return new BridgeConfig(false, "", "");
        }
        return new BridgeConfig(Boolean.parseBoolean(properties.getProperty("enabled", "false").trim()),
                properties.getProperty("endpoint", "").trim(), properties.getProperty("secret", "").trim());
    }

    private static boolean validEndpoint(String endpoint) {
        try {
            URI uri = URI.create(endpoint);
            return "https".equalsIgnoreCase(uri.getScheme())
                    && "forgeholdings.name".equalsIgnoreCase(uri.getHost())
                    && "/api.php".equals(uri.getRawPath())
                    && "action=server-verify".equals(uri.getRawQuery())
                    && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String jsonEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n");
    }

    private record BridgeConfig(boolean enabled, String endpoint, String secret) {}
    private record Identity(String edition, String gamertag, String uuid, String xuidHex) {}
}