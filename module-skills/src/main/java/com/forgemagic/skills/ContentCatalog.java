package com.forgemagic.skills;

import com.forgemagic.api.ClassId;
import com.forgemagic.api.RouteTier;
import com.forgemagic.api.SkillAction;
import com.forgemagic.api.SkillDefinition;
import com.forgemagic.api.SkillTier;

import java.util.List;

/**
 * The deliberately reduced Fern skill catalog.
 *
 * Each playable class has exactly three Mythic skills. Common, Rare, Epic,
 * Legendary, and generated subclass skills are not exposed by the runtime.
 */
public final class ContentCatalog {
    private static final int MYTHIC_SKILLS_PER_CLASS = 3;

    private static final String[][] MYTHIC_NAMES = {
            {"Canopy of Eternity", "Wrath of the Ancients", "Endless Harvest"},
            {"Worldcore Tap", "Heart of the Mountain", "Oracle of the Deep"},
            {"Hammer of Creation", "Flawless Creation", "Sanctum of the Forge"},
            {"Starfall Volley", "Spectral Shaft", "Moonlit Mark"},
            {"Celestial Rebirth", "Sanctuary of Dawn", "Eternal Grace"}
    };

    private static final SkillAction[][] MYTHIC_ACTIONS = {
            {SkillAction.SPEED, SkillAction.KNOCKBACK, SkillAction.MATERIAL_BONUS},
            {SkillAction.ORE_SENSE, SkillAction.ABSORPTION, SkillAction.ORE_SENSE},
            {SkillAction.TOOL_REPAIR, SkillAction.CRAFT_REFUND, SkillAction.FURNACE_SPEED},
            {SkillAction.PROJECTILE_DAMAGE, SkillAction.PROJECTILE_DAMAGE, SkillAction.GLOW},
            {SkillAction.HEAL, SkillAction.REGENERATION, SkillAction.REGENERATION}
    };

    private ContentCatalog() { }

    private static int classIndex(ClassId classId) {
        return switch (classId) {
            case LUMBER -> 0;
            case MINER -> 1;
            case CRAFTSMAN -> 2;
            case MARKSMAN -> 3;
            case HEALER -> 4;
            default -> throw new IllegalArgumentException("novice has no Mythic skill route");
        };
    }

    /** Return the only skills that a playable class may bind or cast. */
    public static List<SkillDefinition> routeSkills(ClassId classId) {
        if (classId == ClassId.NOVICE) {
            return List.of();
        }
        int index = classIndex(classId);
        var skills = new java.util.ArrayList<SkillDefinition>(MYTHIC_SKILLS_PER_CLASS);
        for (int slot = 0; slot < MYTHIC_SKILLS_PER_CLASS; slot++) {
            SkillAction action = MYTHIC_ACTIONS[index][slot];
            skills.add(new SkillDefinition(
                    classId.name().toLowerCase() + "." + RouteTier.MYTHIC.name().toLowerCase() + "." + slot,
                    SkillTier.MYTHIC,
                    10 + slot * 5,
                    120,
                    1 + slot,
                    action,
                    MYTHIC_NAMES[index][slot],
                    description(action)));
        }
        return List.copyOf(skills);
    }

    /** Subclass skills were removed from the playable catalog. */
    public static List<SkillDefinition> subclassSkills(ClassId classId) {
        if (classId == ClassId.NOVICE) {
            return List.of();
        }
        classIndex(classId);
        return List.of();
    }

    /** All playable skills are the same three Mythic route skills. */
    public static List<SkillDefinition> allSkills(ClassId classId) {
        return routeSkills(classId);
    }

    public static int totalRouteSkills() {
        return MYTHIC_SKILLS_PER_CLASS * 5;
    }

    public static int totalSubclassSkills() {
        return 0;
    }

    private static String description(SkillAction action) {
        return switch (action) {
            case ORE_SENSE, ORE_PULL, AREA_MINE -> "Affects ore or stone blocks only and respects class restrictions.";
            case HEAL, REGENERATION, PURIFY, ABSORPTION -> "Applies a bounded vanilla healing or defensive effect; no invulnerability.";
            case PROJECTILE_DAMAGE, ARROW_ACCURACY, ARROW_RECOVERY -> "Modifies arrows using bounded vanilla projectile behavior.";
            case ROOT, SLOW -> "Uses bounded slowness/root timing; no permanent immobilization.";
            default -> "Uses a bounded vanilla-compatible status, crafting, tool, or material effect.";
        };
    }
}
