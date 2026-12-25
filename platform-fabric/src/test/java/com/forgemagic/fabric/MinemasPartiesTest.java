package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;

import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MinemasPartiesTest {
    @Test
    void inviteRequiresAcceptanceAndSharedScoreIsPersisted() {
        MinemasParties parties = new MinemasParties();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();

        assertTrue(parties.create(owner, "Owner").contains("created"));
        assertTrue(parties.invite(owner, member, "Member", 1_000).contains("Invitation sent"));
        assertTrue(parties.describe(member).contains("not in a party"));
        assertTrue(parties.accept(member, "Member", 1_500).contains("joined"));

        parties.addScore(owner, 10);
        parties.addScore(member, 5);
        assertTrue(parties.leaderboard().get(0).contains("15 points"));

        Properties stored = new Properties();
        parties.saveTo(stored);
        MinemasParties restored = new MinemasParties();
        restored.loadFrom(stored);
        assertTrue(restored.describe(member).contains("Party score: 15"));
        restored.addScore(member, 3);
        assertTrue(restored.leaderboard().get(0).contains("18 points"));
    }

    @Test
    void joiningDoesNotImportEarlierPartyScoreAndNewRoundResetsOnlyScore() {
        MinemasParties parties = new MinemasParties();
        UUID owner = UUID.randomUUID();
        UUID lateMember = UUID.randomUUID();

        parties.create(owner, "Owner");
        parties.addScore(owner, 12);
        parties.invite(owner, lateMember, "LateMember", 100);
        parties.accept(lateMember, "LateMember", 101);
        assertTrue(parties.describe(lateMember).contains("Party score: 12"));

        parties.addScore(lateMember, 4);
        assertTrue(parties.describe(owner).contains("Party score: 16"));
        parties.resetScores();
        assertTrue(parties.describe(owner).contains("Party score: 0"));
        assertTrue(parties.describe(lateMember).contains("Members: 2/4"));
    }

    @Test
    void invitationExpiresAndMembershipIsUnique() {
        MinemasParties parties = new MinemasParties();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID otherOwner = UUID.randomUUID();

        parties.create(owner, "Owner");
        parties.create(otherOwner, "Other");
        parties.invite(owner, member, "Member", 10_000);
        assertTrue(parties.accept(member, "Member", 70_000).contains("expired"));

        parties.invite(owner, member, "Member", 80_000);
        assertTrue(parties.accept(member, "Member", 80_001).contains("joined"));
        assertTrue(parties.invite(otherOwner, member, "Member", 80_002).contains("already in a party"));
    }

    @Test
    void ownerTransferLeaveAndDisbandAreConsistent() {
        MinemasParties parties = new MinemasParties();
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();

        parties.create(owner, "Owner");
        parties.invite(owner, member, "Member", 1);
        parties.accept(member, "Member", 2);
        assertTrue(parties.leave(owner).contains("owner must"));
        assertTrue(parties.transfer(owner, member).contains("transferred"));
        assertTrue(parties.leave(owner).contains("left"));
        assertTrue(parties.disband(member).contains("disbanded"));
        assertTrue(parties.describe(member).contains("not in a party"));
        assertTrue(parties.leaderboard().isEmpty());
    }

    @Test
    void rejectsMalformedAndDuplicatePersistedMembership() {
        Properties stored = new Properties();
        UUID owner = UUID.randomUUID();
        UUID shared = UUID.randomUUID();
        stored.setProperty("party.count", "2");
        stored.setProperty("party.0.id", UUID.randomUUID().toString());
        stored.setProperty("party.0.owner", owner.toString());
        stored.setProperty("party.0.score", "4");
        stored.setProperty("party.0.members", owner + "," + shared);
        stored.setProperty("party.1.id", UUID.randomUUID().toString());
        stored.setProperty("party.1.owner", shared.toString());
        stored.setProperty("party.1.score", "9");
        stored.setProperty("party.1.members", shared.toString());

        MinemasParties parties = new MinemasParties();
        parties.loadFrom(stored);
        assertTrue(parties.describe(owner).contains("Party score: 4"));
        assertTrue(parties.describe(shared).contains("not in a party"));
        assertEquals(1, parties.leaderboard().size());
    }

    @Test
    void enforcesFourMemberLimit() {
        MinemasParties parties = new MinemasParties();
        UUID owner = UUID.randomUUID();
        parties.create(owner, "Owner");
        for (int i = 0; i < 3; i++) {
            UUID member = UUID.randomUUID();
            parties.invite(owner, member, "Member" + i, 100);
            assertTrue(parties.accept(member, "Member" + i, 101).contains("joined"));
        }
        UUID fifth = UUID.randomUUID();
        assertTrue(parties.invite(owner, fifth, "Fifth", 102).contains("full"));
    }
}
