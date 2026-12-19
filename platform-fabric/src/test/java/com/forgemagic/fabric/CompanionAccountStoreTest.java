package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CompanionAccountStoreTest {
    @TempDir Path temp;

    @Test
    void accountAndSessionSurviveStoreRestartAndCanBeRevoked() throws Exception {
        Path db = temp.resolve("config/forge-companion/accounts.db");
        UUID player = UUID.randomUUID();
        String token;
        try (CompanionAccountStore store = new CompanionAccountStore(db)) {
            token = store.register("Player@Example.com", "long-password-123".toCharArray(), player);
            assertEquals(player, store.authenticate(token));
        }

        try (CompanionAccountStore restarted = new CompanionAccountStore(db)) {
            assertEquals(player, restarted.authenticate(token));
            String secondToken = restarted.login("player@example.com", "long-password-123".toCharArray());
            assertEquals(player, restarted.authenticate(secondToken));
            assertThrows(IllegalStateException.class,
                    () -> restarted.login("player@example.com", "incorrect-password".toCharArray()));
            restarted.revoke(token);
            assertNull(restarted.authenticate(token));
            assertEquals(player, restarted.authenticate(secondToken));
        }
    }

    @Test
    void emailAndMinecraftIdentityAreBothUnique() throws Exception {
        Path db = temp.resolve("unique/accounts.db");
        UUID player = UUID.randomUUID();
        try (CompanionAccountStore store = new CompanionAccountStore(db)) {
            store.register("one@example.com", "long-password-123".toCharArray(), player);
            assertThrows(IllegalStateException.class,
                    () -> store.register("one@example.com", "another-password".toCharArray(), UUID.randomUUID()));
            assertThrows(IllegalStateException.class,
                    () -> store.register("two@example.com", "another-password".toCharArray(), player));
        }
    }

    @Test
    void rawBearerTokenIsNotStoredInDatabase() throws Exception {
        Path db = temp.resolve("hash/accounts.db");
        try (CompanionAccountStore store = new CompanionAccountStore(db)) {
            String token = store.register("hash@example.com", "long-password-123".toCharArray(), UUID.randomUUID());
            try (var c = DriverManager.getConnection("jdbc:sqlite:" + db.toAbsolutePath());
                 var p = c.prepareStatement("SELECT token_hash FROM sessions");
                 var rows = p.executeQuery()) {
                assertTrue(rows.next());
                assertNotEquals(token, java.util.Base64.getEncoder().encodeToString(rows.getBytes(1)));
            }
        }
    }
}
