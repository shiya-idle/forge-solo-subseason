package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestDimensionProtectionTest {
    @Test
    void protectsEveryConfiguredPreviewAndArenaDimension() {
        assertTrue(TestDimensionProtection.isProtectedDimension("fern:forge_village_test"));
        assertTrue(TestDimensionProtection.isProtectedDimension("fern:forge_christmas_test"));
        assertTrue(TestDimensionProtection.isProtectedDimension("fern:forge_class_arena"));
    }

    @Test
    void leavesUnlistedDimensionsUnprotected() {
        assertFalse(TestDimensionProtection.isProtectedDimension("minecraft:overworld"));
        assertFalse(TestDimensionProtection.isProtectedDimension("fern:survival"));
        assertFalse(TestDimensionProtection.isProtectedDimension("fern:forge_class_arena_extra"));
        assertFalse(TestDimensionProtection.isProtectedDimension(""));
        assertFalse(TestDimensionProtection.isProtectedDimension(null));
    }
}
