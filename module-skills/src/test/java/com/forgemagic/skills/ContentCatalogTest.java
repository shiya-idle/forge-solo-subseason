package com.forgemagic.skills;

import com.forgemagic.api.ClassId;
import com.forgemagic.api.SkillTier;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ContentCatalogTest {
    @Test
    void everyPlayableClassHasExactlyThreeMythicSkills() {
        for (ClassId classId : playableClasses()) {
            var skills = ContentCatalog.routeSkills(classId);
            assertEquals(3, skills.size(), classId + " must have exactly three skills");
            assertTrue(skills.stream().allMatch(skill -> skill.tier() == SkillTier.MYTHIC));
            assertTrue(skills.stream().allMatch(skill -> skill.id().startsWith(classId.name().toLowerCase() + ".mythic.")));
            assertTrue(skills.stream().noneMatch(skill -> skill.description().contains("one-shot")));
        }
    }

    @Test
    void subclassSkillsAreNotUsable() {
        for (ClassId classId : playableClasses()) {
            assertTrue(ContentCatalog.subclassSkills(classId).isEmpty());
            assertEquals(3, ContentCatalog.allSkills(classId).size());
            assertEquals(ContentCatalog.routeSkills(classId), ContentCatalog.allSkills(classId));
        }
    }

    @Test
    void noviceHasNoPlayableSkillSet() {
        assertTrue(ContentCatalog.routeSkills(ClassId.NOVICE).isEmpty());
        assertTrue(ContentCatalog.subclassSkills(ClassId.NOVICE).isEmpty());
        assertTrue(ContentCatalog.allSkills(ClassId.NOVICE).isEmpty());
        assertEquals(15, ContentCatalog.totalRouteSkills());
        assertEquals(0, ContentCatalog.totalSubclassSkills());
    }

    @Test
    void mythicCooldownIsSafe() {
        for (ClassId classId : playableClasses()) {
            assertTrue(ContentCatalog.routeSkills(classId).stream()
                    .allMatch(skill -> skill.baseCooldownSeconds() >= 90));
        }
    }

    private static ClassId[] playableClasses() {
        return new ClassId[]{ClassId.LUMBER, ClassId.MINER, ClassId.CRAFTSMAN, ClassId.MARKSMAN, ClassId.HEALER};
    }
}
