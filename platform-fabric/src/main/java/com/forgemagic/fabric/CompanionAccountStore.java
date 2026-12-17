package com.forgemagic.fabric;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Persistent companion accounts and bearer sessions. The database is server-owned. */
final class CompanionAccountStore implements AutoCloseable {
    private static final int ITERATIONS = 600_000;
    private static final int KEY_BITS = 256;
    private static final long SESSION_TTL_MS = Duration.ofDays(365).toMillis();
    private final String jdbcUrl;
    private final SecureRandom random = new SecureRandom();

    CompanionAccountStore(java.nio.file.Path databaseFile) throws SQLException, java.io.IOException {
        java.nio.file.Files.createDirectories(databaseFile.toAbsolutePath().getParent());
        restrictPermissions(databaseFile.toAbsolutePath().getParent(), "rwx------");
        Class.forName("org.sqlite.JDBC");
        this.jdbcUrl = "jdbc:sqlite:" + databaseFile.toAbsolutePath();
        try (Connection c = connect(); var s = c.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("CREATE TABLE IF NOT EXISTS accounts (id INTEGER PRIMARY KEY AUTOINCREMENT, email TEXT NOT NULL COLLATE NOCASE UNIQUE, player_uuid TEXT NOT NULL UNIQUE, password_salt BLOB NOT NULL, password_hash BLOB NOT NULL, created_at INTEGER NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS sessions (token_hash BLOB PRIMARY KEY, player_uuid TEXT NOT NULL, expires_at INTEGER NOT NULL, created_at INTEGER NOT NULL, FOREIGN KEY(player_uuid) REFERENCES accounts(player_uuid) ON DELETE CASCADE)");
            s.execute("CREATE INDEX IF NOT EXISTS sessions_player_idx ON sessions(player_uuid)");
        }
        restrictPermissions(databaseFile.toAbsolutePath(), "rw-------");
    }

    private void restrictPermissions(java.nio.file.Path path, String mode) {
        try {
            java.nio.file.Files.setPosixFilePermissions(path, java.nio.file.attribute.PosixFilePermissions.fromString(mode));
        } catch (UnsupportedOperationException | java.io.IOException ignored) {
            // Non-POSIX filesystems retain their platform defaults.
        }
    }

    synchronized String register(String email, char[] password, UUID playerId) throws Exception {
        String normalized = normalizeEmail(email);
        validatePassword(password);
        byte[] salt = randomBytes(16);
        byte[] hash = passwordHash(password, salt);
        long now = System.currentTimeMillis();
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement(
                "INSERT INTO accounts(email,player_uuid,password_salt,password_hash,created_at) VALUES(?,?,?,?,?)")) {
            p.setString(1, normalized); p.setString(2, playerId.toString());
            p.setBytes(3, salt); p.setBytes(4, hash); p.setLong(5, now); p.executeUpdate();
        } catch (SQLException e) {
            if (e.getMessage() != null && e.getMessage().toLowerCase(java.util.Locale.ROOT).contains("unique")) {
                throw new IllegalStateException("email_or_player_already_linked");
            }
            throw e;
        }
        return createSession(playerId);
    }

    synchronized String login(String email, char[] password) throws Exception {
        String normalized;
        try { normalized = normalizeEmail(email); }
        catch (IllegalArgumentException e) { throw new IllegalStateException("invalid_credentials"); }
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement(
                "SELECT player_uuid,password_salt,password_hash FROM accounts WHERE email=?")) {
            p.setString(1, normalized);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) throw new IllegalStateException("invalid_credentials");
                byte[] expected = r.getBytes(3);
                byte[] actual = passwordHash(password, r.getBytes(2));
                if (!MessageDigest.isEqual(expected, actual)) throw new IllegalStateException("invalid_credentials");
                return createSession(UUID.fromString(r.getString(1)));
            }
        }
    }

    synchronized UUID authenticate(String token) throws SQLException {
        if (token == null || token.length() > 128) return null;
        byte[] digest = sha256(token.getBytes(StandardCharsets.UTF_8));
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement(
                "SELECT player_uuid,expires_at FROM sessions WHERE token_hash=?")) {
            p.setBytes(1, digest);
            try (ResultSet r = p.executeQuery()) {
                if (!r.next()) return null;
                if (r.getLong(2) < System.currentTimeMillis()) {
                    try (PreparedStatement d = c.prepareStatement("DELETE FROM sessions WHERE token_hash=?")) {
                        d.setBytes(1, digest); d.executeUpdate();
                    }
                    return null;
                }
                return UUID.fromString(r.getString(1));
            }
        }
    }

    synchronized void revoke(String token) throws SQLException {
        if (token == null || token.length() > 128) return;
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement("DELETE FROM sessions WHERE token_hash=?")) {
            p.setBytes(1, sha256(token.getBytes(StandardCharsets.UTF_8))); p.executeUpdate();
        }
    }

    synchronized void revokePlayer(UUID playerId) throws SQLException {
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement("DELETE FROM sessions WHERE player_uuid=?")) {
            p.setString(1, playerId.toString()); p.executeUpdate();
        }
    }

    private String createSession(UUID playerId) throws Exception {
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(32));
        long now = System.currentTimeMillis();
        try (Connection c = connect(); PreparedStatement p = c.prepareStatement(
                "INSERT INTO sessions(token_hash,player_uuid,expires_at,created_at) VALUES(?,?,?,?)")) {
            p.setBytes(1, sha256(token.getBytes(StandardCharsets.UTF_8)));
            p.setString(2, playerId.toString()); p.setLong(3, now + SESSION_TTL_MS); p.setLong(4, now); p.executeUpdate();
        }
        return token;
    }

    private Connection connect() throws SQLException {
        Connection c = DriverManager.getConnection(jdbcUrl);
        try (var s = c.createStatement()) { s.execute("PRAGMA foreign_keys=ON"); s.execute("PRAGMA busy_timeout=5000"); }
        return c;
    }

    private String normalizeEmail(String email) {
        if (email == null) throw new IllegalArgumentException("invalid_email");
        String value = email.trim().toLowerCase(java.util.Locale.ROOT);
        if (value.length() > 254 || !value.matches("[a-z0-9._%+-]{1,64}@[a-z0-9.-]{1,189}\\.[a-z]{2,24}")) {
            throw new IllegalArgumentException("invalid_email");
        }
        return value;
    }

    private void validatePassword(char[] password) {
        if (password == null || password.length < 10 || password.length > 128) {
            throw new IllegalArgumentException("password_must_be_10_to_128_characters");
        }
    }

    private byte[] passwordHash(char[] password, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, KEY_BITS);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }

    private byte[] randomBytes(int size) { byte[] b = new byte[size]; random.nextBytes(b); return b; }
    private byte[] sha256(byte[] value) {
        try { return MessageDigest.getInstance("SHA-256").digest(value); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    @Override public void close() { }
}
