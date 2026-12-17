package com.forgemagic.fabric;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Loopback-only HTTP bridge. Put a TLS reverse proxy in front of 127.0.0.1:8765;
 * never expose this listener directly to the public internet.
 */
final class CompanionHttpBridge implements AutoCloseable {
    private static final long PAIR_TTL_MS = Duration.ofMinutes(5).toMillis();
    private static final long TOKEN_TTL_MS = Duration.ofHours(12).toMillis();
    private static final int MAX_BODY_BYTES = 4096;

    private final ForgeSoloFabric mod;
    private final MinecraftServer server;
    private final HttpServer http;
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private final SecureRandom random = new SecureRandom();
    private static final String PAIR_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final Map<String, PairingCode> pairingCodes = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastActionAt = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastInputAt = new ConcurrentHashMap<>();
    private final AtomicInteger pairingAttempts = new AtomicInteger();
    private volatile long pairingWindowStart = System.currentTimeMillis();

    CompanionHttpBridge(ForgeSoloFabric mod, MinecraftServer server) throws IOException {
        this.mod = mod;
        this.server = server;
        this.http = HttpServer.create(new InetSocketAddress("127.0.0.1", 8765), 16);
        http.setExecutor(workers);
        http.createContext("/pair", this::handlePair);
        http.createContext("/snapshot", this::handleSnapshot);
        http.createContext("/action", this::handleAction);
        http.createContext("/revoke", this::handleRevoke);
        http.start();
    }

    String issuePairingCode(ServerPlayer player) {
        String code = randomPairingCode();
        long expiry = System.currentTimeMillis() + PAIR_TTL_MS;
        long now = System.currentTimeMillis();
        pairingCodes.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now
                || entry.getValue().playerId().equals(player.getUUID()));
        sessions.entrySet().removeIf(entry -> entry.getValue().expiresAt() < now
                || entry.getValue().playerId().equals(player.getUUID()));
        lastActionAt.remove(player.getUUID());
        lastInputAt.remove(player.getUUID());
        pairingCodes.put(code, new PairingCode(player.getUUID(), expiry));
        ForgeSoloFabric.LOGGER.info("Companion pairing code issued; pendingCodes={}, expiresInSeconds=300",
                pairingCodes.size());
        return code;
    }

    void revokePlayer(UUID playerId) {
        pairingCodes.entrySet().removeIf(entry -> entry.getValue().playerId().equals(playerId));
        sessions.entrySet().removeIf(entry -> entry.getValue().playerId().equals(playerId));
        lastActionAt.remove(playerId);
        lastInputAt.remove(playerId);
    }

    private void handlePair(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { reply(exchange, 405, error("method_not_allowed")); return; }
        if (!allowPairAttempt()) { reply(exchange, 429, error("pair_rate_limited")); return; }
        JsonObject body = readJson(exchange);
        if (body == null || !body.has("code") || !body.get("code").isJsonPrimitive()
                || !body.getAsJsonPrimitive("code").isString()) {
            reply(exchange, 400, error("invalid_request")); return;
        }
        String code = body.get("code").getAsString().trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-HJ-NP-Z2-9]{8}")) { reply(exchange, 400, error("invalid_request")); return; }
        PairingCode pending = pairingCodes.get(code);
        if (pending == null) {
            ForgeSoloFabric.LOGGER.warn("Companion pairing rejected: code not found (unknown, replaced, or already used); pendingCodes={}",
                    pairingCodes.size());
            reply(exchange, 401, error("invalid_or_expired_pairing_code")); return;
        }
        if (pending.expiresAt() < System.currentTimeMillis()) {
            pairingCodes.remove(code, pending);
            ForgeSoloFabric.LOGGER.warn("Companion pairing rejected: code expired");
            reply(exchange, 401, error("invalid_or_expired_pairing_code")); return;
        }
        if (!pairingCodes.remove(code, pending)) {
            ForgeSoloFabric.LOGGER.warn("Companion pairing rejected: code was consumed by another request");
            reply(exchange, 401, error("invalid_or_expired_pairing_code")); return;
        }
        ForgeSoloFabric.LOGGER.info("Companion pairing accepted");
        String token = randomToken(32);
        sessions.put(token, new Session(pending.playerId(), System.currentTimeMillis() + TOKEN_TTL_MS));
        JsonObject result = new JsonObject();
        result.addProperty("token", token);
        result.addProperty("expiresInSeconds", TOKEN_TTL_MS / 1000);
        reply(exchange, 200, result);
    }

    private void handleSnapshot(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) { reply(exchange, 405, error("method_not_allowed")); return; }
        Session session = authenticate(exchange);
        if (session == null) { reply(exchange, 401, error("unauthorized")); return; }
        try {
            JsonObject snapshot = onServer(() -> {
                ServerPlayer player = server.getPlayerList().getPlayer(session.playerId());
                return player == null ? null : mod.companionSnapshot(player);
            });
            if (snapshot == null) reply(exchange, 409, error("player_offline"));
            else reply(exchange, 200, snapshot);
        } catch (Exception error) {
            reply(exchange, 503, error("server_busy"));
        }
    }

    private void handleRevoke(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { reply(exchange, 405, error("method_not_allowed")); return; }
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith("Bearer ")) { reply(exchange, 401, error("unauthorized")); return; }
        String token = header.substring(7).trim();
        Session session = sessions.remove(token);
        if (session == null || session.expiresAt() < System.currentTimeMillis()) {
            reply(exchange, 401, error("unauthorized")); return;
        }
        pairingCodes.entrySet().removeIf(entry -> entry.getValue().playerId().equals(session.playerId()));
        lastActionAt.remove(session.playerId());
        lastInputAt.remove(session.playerId());
        JsonObject result = new JsonObject();
        result.addProperty("revoked", true);
        reply(exchange, 200, result);
    }

    private void handleAction(HttpExchange exchange) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { reply(exchange, 405, error("method_not_allowed")); return; }
        Session session = authenticate(exchange);
        if (session == null) { reply(exchange, 401, error("unauthorized")); return; }
        long now = System.currentTimeMillis();
        JsonObject body = readJson(exchange);
        if (body == null || !body.has("action") || !body.has("target")
                || !body.get("action").isJsonPrimitive() || !body.getAsJsonPrimitive("action").isString()
                || !body.get("target").isJsonPrimitive() || !body.getAsJsonPrimitive("target").isString()) {
            reply(exchange, 400, error("invalid_request")); return;
        }
        String action = body.getAsJsonPrimitive("action").getAsString();
        String target = body.getAsJsonPrimitive("target").getAsString();
        if (action.length() > 16 || target.length() > 160) {
            reply(exchange, 400, error("invalid_request")); return;
        }
        boolean continuousInput = action.equals("move") || action.equals("sprint") || action.equals("crouch");
        if (continuousInput) {
            Long previous = lastInputAt.put(session.playerId(), now);
            if (previous != null && now - previous < 30) { reply(exchange, 429, error("input_rate_limited")); return; }
        } else {
            Long previous = lastActionAt.put(session.playerId(), now);
            if (previous != null && now - previous < 180) { reply(exchange, 429, error("action_rate_limited")); return; }
        }
        try {
            boolean accepted = onServer(() -> {
                ServerPlayer player = server.getPlayerList().getPlayer(session.playerId());
                return player != null && mod.companionAction(player, action, target);
            });
            JsonObject result = new JsonObject();
            result.addProperty("accepted", accepted);
            reply(exchange, accepted ? 200 : 422, result);
        } catch (Exception error) {
            reply(exchange, 503, error("server_busy"));
        }
    }

    private Session authenticate(HttpExchange exchange) {
        String header = exchange.getRequestHeaders().getFirst("Authorization");
        if (header == null || !header.startsWith("Bearer ")) return null;
        String token = header.substring(7).trim();
        Session session = sessions.get(token);
        if (session == null) return null;
        if (session.expiresAt() < System.currentTimeMillis()) {
            sessions.remove(token);
            return null;
        }
        return session;
    }

    private boolean allowPairAttempt() {
        long now = System.currentTimeMillis();
        if (now - pairingWindowStart >= 60_000) {
            synchronized (this) {
                if (now - pairingWindowStart >= 60_000) {
                    pairingWindowStart = now;
                    pairingAttempts.set(0);
                }
            }
        }
        return pairingAttempts.incrementAndGet() <= 12;
    }

    private JsonObject readJson(HttpExchange exchange) throws IOException {
        byte[] bytes = exchange.getRequestBody().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length == 0 || bytes.length > MAX_BODY_BYTES) return null;
        try { return JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8)).getAsJsonObject(); }
        catch (RuntimeException ignored) { return null; }
    }

    private <T> T onServer(java.util.concurrent.Callable<T> task) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        server.execute(() -> {
            try { result.complete(task.call()); }
            catch (Throwable error) { result.completeExceptionally(error); }
        });
        return result.get(3, TimeUnit.SECONDS);
    }

    private String randomPairingCode() {
        StringBuilder code = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            code.append(PAIR_CODE_ALPHABET.charAt(random.nextInt(PAIR_CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    private String randomToken(int bytes) {
        byte[] data = new byte[bytes];
        random.nextBytes(data);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    private JsonObject error(String code) {
        JsonObject result = new JsonObject();
        result.addProperty("error", code);
        return result;
    }

    private void reply(HttpExchange exchange, int status, JsonObject payload) throws IOException {
        byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        try (var output = exchange.getResponseBody()) { output.write(bytes); }
    }

    @Override
    public void close() {
        pairingCodes.clear();
        sessions.clear();
        http.stop(0);
        workers.shutdownNow();
    }

    private record PairingCode(UUID playerId, long expiresAt) { }
    private record Session(UUID playerId, long expiresAt) { }
}
