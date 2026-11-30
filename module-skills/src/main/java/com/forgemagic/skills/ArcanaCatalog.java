package com.forgemagic.skills;

import java.util.List;

/**
 * Fern Arcana talents are separate unlockable talents, not additional class
 * skill slots. Each playable class still exposes exactly three Mythic skills.
 */
public final class ArcanaCatalog {
    public enum Arcana { FLAME, FROST, LIGHT }

    public record Talent(String id, Arcana arcana, String displayName, String description) {
        public Talent {
            if (id == null || id.isBlank() || arcana == null || displayName == null || displayName.isBlank()
                    || description == null || description.isBlank()) {
                throw new IllegalArgumentException("invalid Arcana talent");
            }
        }
    }

    private static final List<Talent> TALENTS = List.of(
            new Talent("arcana.flame.incendiary_attack", Arcana.FLAME, "Incendiary Attack",
                    "Empowers the next successful attack with a bounded flame effect."),
            new Talent("arcana.flame.war_gods_rage", Arcana.FLAME, "War God's Rage",
                    "Temporarily increases offensive pressure while preserving server-side limits."),
            new Talent("arcana.frost.frost_bite", Arcana.FROST, "Frost Bite",
                    "Applies a short, bounded frost slow to a valid target."),
            new Talent("arcana.frost.peerless_tang_jade_empress_scorpion", Arcana.FROST,
                    "Peerless Tang: The Jade Empress Scorpion",
                    "A precision frost talent with a bounded single-target effect."),
            new Talent("arcana.light.blinding_light", Arcana.LIGHT, "Blinding Light",
                    "Creates a brief, bounded light disruption without permanent blindness."),
            new Talent("arcana.light.baldys_might", Arcana.LIGHT, "Baldy's Might",
                    "Grants a bounded defensive and recovery effect."));

    private ArcanaCatalog() { }

    public static List<Talent> all() { return TALENTS; }

    public static List<Talent> forArcana(Arcana arcana) {
        return TALENTS.stream().filter(talent -> talent.arcana() == arcana).toList();
    }

    public static Talent byId(String id) {
        return TALENTS.stream().filter(talent -> talent.id().equals(id)).findFirst().orElse(null);
    }
}
