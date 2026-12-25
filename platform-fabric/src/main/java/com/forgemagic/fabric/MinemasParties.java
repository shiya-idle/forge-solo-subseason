package com.forgemagic.fabric;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * Small server-side Minemas party model. Player UUIDs are authoritative;
 * names are never used for identity. Pending invitations are deliberately
 * transient and expire after one minute.
 */
final class MinemasParties {
    static final int MAX_MEMBERS = 4;
    static final long INVITE_TTL_MILLIS = 60_000L;

    private final Map<UUID, Party> parties = new HashMap<>();
    private final Map<UUID, Invitation> invitations = new HashMap<>();
    private final Map<UUID, UUID> membership = new HashMap<>();

    String create(UUID owner, String ownerName) {
        if (membership.containsKey(owner)) return "You are already in a party.";
        Party party = new Party(UUID.randomUUID(), owner);
        party.members.add(owner);
        party.names.put(owner, safeName(ownerName));
        parties.put(party.id, party);
        membership.put(owner, party.id);
        return "Party created. Invite players with /minemas party invite <player>.";
    }

    String invite(UUID owner, UUID target, String targetName, long now) {
        Party party = partyOf(owner);
        if (party == null || !party.owner.equals(owner)) return "Only a party owner can invite players.";
        if (owner.equals(target)) return "You cannot invite yourself.";
        if (membership.containsKey(target)) return "That player is already in a party.";
        if (party.members.size() >= MAX_MEMBERS) return "Your party is full (maximum 4 players).";
        invitations.put(target, new Invitation(party.id, owner, safeName(targetName), now + INVITE_TTL_MILLIS));
        return "Invitation sent to " + safeName(targetName) + ". It expires in 60 seconds.";
    }

    String accept(UUID target, String targetName, long now) {
        Invitation invitation = invitations.remove(target);
        if (invitation == null) return "You have no pending party invitation.";
        if (now >= invitation.expiresAt) return "That party invitation has expired.";
        if (membership.containsKey(target)) return "You are already in a party.";
        Party party = parties.get(invitation.partyId);
        if (party == null || party.members.size() >= MAX_MEMBERS) return "That party is no longer available.";
        party.members.add(target);
        party.names.put(target, safeName(targetName));
        membership.put(target, party.id);
        return "You joined " + party.names.get(party.owner) + "'s party.";
    }

    String decline(UUID target) {
        return invitations.remove(target) == null
                ? "You have no pending party invitation."
                : "Party invitation declined.";
    }

    String leave(UUID player) {
        Party party = partyOf(player);
        if (party == null) return "You are not in a party.";
        if (party.owner.equals(player)) return "The owner must transfer ownership or disband the party.";
        party.members.remove(player);
        party.names.remove(player);
        membership.remove(player);
        return "You left the party.";
    }

    String transfer(UUID owner, UUID target) {
        Party party = partyOf(owner);
        if (party == null || !party.owner.equals(owner)) return "Only a party owner can transfer ownership.";
        if (!party.members.contains(target)) return "That player is not in your party.";
        party.owner = target;
        return "Party ownership transferred.";
    }

    String disband(UUID owner) {
        Party party = partyOf(owner);
        if (party == null || !party.owner.equals(owner)) return "Only a party owner can disband the party.";
        for (UUID member : party.members) membership.remove(member);
        parties.remove(party.id);
        // Disbanding intentionally discards this party's current-round score;
        // it is never transferred to another party.
        return "Party disbanded. Its current-round party score was discarded.";
    }

    void addScore(UUID player, int amount) {
        if (amount <= 0) return;
        Party party = partyOf(player);
        if (party != null) party.score = (int) Math.min(Integer.MAX_VALUE, (long) party.score + amount);
    }

    String describe(UUID player) {
        Party party = partyOf(player);
        if (party == null) return "You are not in a party.";
        return "Party score: " + party.score + " | Members: " + party.members.size()
                + "/" + MAX_MEMBERS + " | Owner: " + party.names.getOrDefault(party.owner, shortId(party.owner));
    }

    List<String> leaderboard() {
        List<Party> ordered = new ArrayList<>(parties.values());
        ordered.sort((a, b) -> {
            int byScore = Integer.compare(b.score, a.score);
            return byScore != 0 ? byScore : a.id.compareTo(b.id);
        });
        List<String> lines = new ArrayList<>();
        int rank = 1;
        for (Party party : ordered) {
            lines.add(rank++ + ". " + party.names.getOrDefault(party.owner, shortId(party.owner))
                    + "'s party — " + party.score + " points (" + party.members.size() + " members)");
            if (lines.size() == 10) break;
        }
        return lines;
    }

    void resetScores() {
        for (Party party : parties.values()) party.score = 0;
        invitations.clear();
    }

    void saveTo(Properties properties) {
        properties.setProperty("party.count", Integer.toString(parties.size()));
        int index = 0;
        for (Party party : parties.values()) {
            String prefix = "party." + index++ + ".";
            properties.setProperty(prefix + "id", party.id.toString());
            properties.setProperty(prefix + "owner", party.owner.toString());
            properties.setProperty(prefix + "score", Integer.toString(party.score));
            List<String> members = new ArrayList<>();
            for (UUID member : party.members) members.add(member.toString());
            properties.setProperty(prefix + "members", String.join(",", members));
            for (UUID member : party.members) {
                properties.setProperty(prefix + "name." + member, party.names.getOrDefault(member, ""));
            }
        }
    }

    void loadFrom(Properties properties) {
        parties.clear();
        membership.clear();
        invitations.clear();
        int count;
        try {
            count = Integer.parseInt(properties.getProperty("party.count", "0"));
            if (count < 0 || count > 10_000) throw new IllegalArgumentException("invalid party count");
        } catch (RuntimeException invalid) {
            return;
        }
        Set<UUID> seenMembers = new HashSet<>();
        for (int i = 0; i < count; i++) {
            String prefix = "party." + i + ".";
            try {
                UUID id = UUID.fromString(properties.getProperty(prefix + "id", ""));
                UUID owner = UUID.fromString(properties.getProperty(prefix + "owner", ""));
                int score = Integer.parseInt(properties.getProperty(prefix + "score", "0"));
                if (score < 0) continue;
                String rawMembers = properties.getProperty(prefix + "members", "");
                String[] values = rawMembers.split(",");
                if (values.length < 1 || values.length > MAX_MEMBERS) continue;
                Party party = new Party(id, owner);
                party.score = score;
                boolean valid = true;
                for (String value : values) {
                    UUID member = UUID.fromString(value);
                    if (!party.members.add(member) || seenMembers.contains(member)) {
                        valid = false;
                        break;
                    }
                    party.names.put(member, safeName(properties.getProperty(prefix + "name." + member, "")));
                }
                if (!valid || !party.members.contains(owner) || parties.containsKey(id)) continue;
                parties.put(id, party);
                for (UUID member : party.members) {
                    membership.put(member, id);
                    seenMembers.add(member);
                }
            } catch (RuntimeException malformed) {
                // Fail closed for this party record; valid unrelated parties remain loadable.
            }
        }
    }

    private Party partyOf(UUID member) {
        UUID id = membership.get(member);
        return id == null ? null : parties.get(id);
    }

    private static String safeName(String name) {
        if (name == null || name.isBlank()) return "Player";
        String cleaned = name.replaceAll("[\\r\\n§]", "");
        return cleaned.isBlank() ? "Player" : cleaned.substring(0, Math.min(16, cleaned.length()));
    }

    private static String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }

    private static final class Party {
        final UUID id;
        UUID owner;
        int score;
        final Set<UUID> members = new HashSet<>();
        final Map<UUID, String> names = new HashMap<>();
        Party(UUID id, UUID owner) { this.id = id; this.owner = owner; }
    }

    private record Invitation(UUID partyId, UUID owner, String targetName, long expiresAt) { }
}
