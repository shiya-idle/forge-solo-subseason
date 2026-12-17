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
import java.sql.SQLException;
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

/** Loopback-only HTTPS-proxied companion API. Never expose this listener directly. */
final class CompanionHttpBridge implements AutoCloseable {
    private static final long PAIR_TTL_MS = Duration.ofMinutes(5).toMillis();
    private static final int MAX_BODY_BYTES = 4096;
    private static final String PAIR_CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private final ForgeSoloFabric mod;
    private final MinecraftServer server;
    private final HttpServer http;
    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private final SecureRandom random = new SecureRandom();
    private final CompanionAccountStore accounts;
    private final Map<String, PairingCode> pairingCodes = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastActionAt = new ConcurrentHashMap<>();
    private final AtomicInteger authAttempts = new AtomicInteger();
    private volatile long authWindowStart = System.currentTimeMillis();

    CompanionHttpBridge(ForgeSoloFabric mod, MinecraftServer server) throws IOException {
        this.mod = mod;
        this.server = server;
        try {
            this.accounts = new CompanionAccountStore(java.nio.file.Path.of("config", "forge-companion", "accounts.db"));
        } catch (Exception e) {
            throw new IOException("Could not initialize persistent companion account database", e);
        }
        this.http = HttpServer.create(new InetSocketAddress("127.0.0.1", 8765), 16);
        http.setExecutor(workers);
        http.createContext("/register", this::handleRegister);
        http.createContext("/login", this::handleLogin);
        http.createContext("/snapshot", this::handleSnapshot);
        http.createContext("/action", this::handleAction);
        http.createContext("/revoke", this::handleRevoke);
        http.start();
    }

    String issuePairingCode(ServerPlayer player) {
        String code = randomPairingCode();
        long now = System.currentTimeMillis();
        pairingCodes.entrySet().removeIf(e -> e.getValue().expiresAt() < now || e.getValue().playerId().equals(player.getUUID()));
        pairingCodes.put(code, new PairingCode(player.getUUID(), now + PAIR_TTL_MS));
        ForgeSoloFabric.LOGGER.info("Companion account-link code issued; expiresInSeconds=300");
        return code;
    }

    void revokePlayer(UUID playerId) {
        pairingCodes.entrySet().removeIf(e -> e.getValue().playerId().equals(playerId));
        try { accounts.revokePlayer(playerId); }
        catch (SQLException e) { ForgeSoloFabric.LOGGER.error("Could not revoke companion sessions for player {}", playerId, e); }
        lastActionAt.remove(playerId);
    }

    private void handleRegister(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { reply(ex,405,error("method_not_allowed")); return; }
        if (!allowAuthAttempt()) { reply(ex,429,error("auth_rate_limited")); return; }
        JsonObject body = readJson(ex);
        if (!hasString(body,"email") || !hasString(body,"password") || !hasString(body,"code")) {
            reply(ex,400,error("invalid_request")); return;
        }
        String email = body.get("email").getAsString().trim();
        String rawPassword = body.get("password").getAsString();
        if (rawPassword.length() < 10 || rawPassword.length() > 128
                || !email.toLowerCase(java.util.Locale.ROOT).matches("[a-z0-9._%+-]{1,64}@[a-z0-9.-]{1,189}\\\\.[a-z]{2,24}")) {
            reply(ex,400,error("invalid_request")); return;
        }
        String code = body.get("code").getAsString().trim().toUpperCase(java.util.Locale.ROOT);
        if (!code.matches("[A-HJ-NP-Z2-9]{8}")) { reply(ex,400,error("invalid_request")); return; }
        PairingCode pending = pairingCodes.get(code);
        if (pending == null || pending.expiresAt() < System.currentTimeMillis()) {
            if (pending != null) pairingCodes.remove(code,pending);
            reply(ex,401,error("invalid_or_expired_pairing_code")); return;
        }
        if (!pairingCodes.remove(code,pending)) { reply(ex,401,error("invalid_or_expired_pairing_code")); return; }
        char[] password = body.get("password").getAsString().toCharArray();
        try {
            String token = accounts.register(body.get("email").getAsString(),password,pending.playerId());
            reply(ex,200,authResult(token));
        } catch (IllegalArgumentException | IllegalStateException e) {
            reply(ex, e.getMessage()!=null && e.getMessage().startsWith("password_") ? 400 : 409,error(safeError(e)));
        } catch (Exception e) {
            ForgeSoloFabric.LOGGER.error("Companion account registration failed",e);
            reply(ex,500,error("account_storage_error"));
        } finally { java.util.Arrays.fill(password,'\0'); }
    }

    private void handleLogin(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { reply(ex,405,error("method_not_allowed")); return; }
        if (!allowAuthAttempt()) { reply(ex,429,error("auth_rate_limited")); return; }
        JsonObject body=readJson(ex);
        if (!hasString(body,"email") || !hasString(body,"password")) { reply(ex,400,error("invalid_request")); return; }
        char[] password=body.get("password").getAsString().toCharArray();
        try {
            String token=accounts.login(body.get("email").getAsString(),password);
            reply(ex,200,authResult(token));
        } catch (IllegalStateException e) {
            reply(ex,401,error("invalid_credentials"));
        } catch (Exception e) {
            ForgeSoloFabric.LOGGER.error("Companion login failed",e);
            reply(ex,500,error("account_storage_error"));
        } finally { java.util.Arrays.fill(password,'\0'); }
    }

    private void handleSnapshot(HttpExchange ex) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) { reply(ex,405,error("method_not_allowed")); return; }
        UUID playerId=authenticate(ex);
        if (playerId==null) { reply(ex,401,error("unauthorized")); return; }
        try {
            JsonObject snapshot=onServer(() -> {
                ServerPlayer player=server.getPlayerList().getPlayer(playerId);
                return player==null?null:mod.companionSnapshot(player);
            });
            if(snapshot==null) reply(ex,409,error("player_offline")); else reply(ex,200,snapshot);
        } catch(Exception e) { reply(ex,503,error("server_busy")); }
    }

    private void handleRevoke(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { reply(ex,405,error("method_not_allowed")); return; }
        String token=bearer(ex);
        if(token==null) { reply(ex,401,error("unauthorized")); return; }
        try {
            UUID playerId=accounts.authenticate(token);
            if(playerId==null) { reply(ex,401,error("unauthorized")); return; }
            accounts.revoke(token);
            JsonObject result=new JsonObject(); result.addProperty("revoked",true); reply(ex,200,result);
        } catch(SQLException e) { reply(ex,503,error("account_storage_error")); }
    }

    private void handleAction(HttpExchange ex) throws IOException {
        if (!"POST".equals(ex.getRequestMethod())) { reply(ex,405,error("method_not_allowed")); return; }
        UUID playerId=authenticate(ex);
        if(playerId==null) { reply(ex,401,error("unauthorized")); return; }
        JsonObject body=readJson(ex);
        if(!hasString(body,"action") || !hasString(body,"target")) { reply(ex,400,error("invalid_request")); return; }
        String action=body.get("action").getAsString(), target=body.get("target").getAsString();
        if(action.length()>16 || target.length()>160) { reply(ex,400,error("invalid_request")); return; }
        long now=System.currentTimeMillis();
        Long previous=lastActionAt.put(playerId,now);
        if(previous!=null && now-previous<180) { reply(ex,429,error("action_rate_limited")); return; }
        try {
            boolean accepted=onServer(() -> {
                ServerPlayer player=server.getPlayerList().getPlayer(playerId);
                return player!=null && mod.companionAction(player,action,target);
            });
            JsonObject result=new JsonObject(); result.addProperty("accepted",accepted);
            reply(ex,accepted?200:422,result);
        } catch(Exception e) { reply(ex,503,error("server_busy")); }
    }

    private UUID authenticate(HttpExchange ex) {
        String token=bearer(ex);
        if(token==null) return null;
        try { return accounts.authenticate(token); }
        catch(SQLException e) { ForgeSoloFabric.LOGGER.error("Companion session lookup failed",e); return null; }
    }
    private String bearer(HttpExchange ex) {
        String h=ex.getRequestHeaders().getFirst("Authorization");
        if(h==null || !h.startsWith("Bearer ")) return null;
        String token=h.substring(7).trim();
        return token.length()<=128?token:null;
    }
    private boolean allowAuthAttempt() {
        long now=System.currentTimeMillis();
        if(now-authWindowStart>=60_000) synchronized(this) {
            if(now-authWindowStart>=60_000) { authWindowStart=now; authAttempts.set(0); }
        }
        return authAttempts.incrementAndGet()<=10;
    }
    private boolean hasString(JsonObject o,String key) {
        return o!=null && o.has(key) && o.get(key).isJsonPrimitive() && o.getAsJsonPrimitive(key).isString()
                && o.get(key).getAsString().length()<=512;
    }
    private JsonObject readJson(HttpExchange ex) throws IOException {
        byte[] bytes=ex.getRequestBody().readNBytes(MAX_BODY_BYTES+1);
        if(bytes.length==0 || bytes.length>MAX_BODY_BYTES) return null;
        try { return JsonParser.parseString(new String(bytes,StandardCharsets.UTF_8)).getAsJsonObject(); }
        catch(RuntimeException e) { return null; }
    }
    private String safeError(Exception e) {
        String m=e.getMessage();
        if("email_or_player_already_linked".equals(m)) return m;
        if("password_must_be_10_to_128_characters".equals(m)) return m;
        return "invalid_request";
    }
    private JsonObject authResult(String token) {
        JsonObject result=new JsonObject(); result.addProperty("token",token); result.addProperty("expiresInSeconds",31536000L); return result;
    }
    private <T> T onServer(java.util.concurrent.Callable<T> task) throws Exception {
        CompletableFuture<T> result=new CompletableFuture<>();
        server.execute(() -> { try { result.complete(task.call()); } catch(Throwable e) { result.completeExceptionally(e); } });
        return result.get(3,TimeUnit.SECONDS);
    }
    private String randomPairingCode() {
        StringBuilder b=new StringBuilder(8);
        for(int i=0;i<8;i++) b.append(PAIR_CODE_ALPHABET.charAt(random.nextInt(PAIR_CODE_ALPHABET.length())));
        return b.toString();
    }
    private JsonObject error(String code) { JsonObject o=new JsonObject(); o.addProperty("error",code); return o; }
    private void reply(HttpExchange ex,int status,JsonObject payload) throws IOException {
        byte[] bytes=payload.toString().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type","application/json; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control","no-store");
        ex.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        ex.sendResponseHeaders(status,bytes.length);
        try(var out=ex.getResponseBody()) { out.write(bytes); }
    }
    @Override public void close() {
        pairingCodes.clear(); http.stop(0); workers.shutdownNow(); accounts.close();
    }
    private record PairingCode(UUID playerId,long expiresAt) { }
}
