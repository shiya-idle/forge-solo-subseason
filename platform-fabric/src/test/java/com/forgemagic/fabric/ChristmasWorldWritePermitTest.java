package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChristmasWorldWritePermitTest {
    @Test
    void permitIsInactiveByDefault() {
        assertFalse(ChristmasWorldWritePermit.isActive());
    }

    @Test
    void permitIsActiveOnlyDuringAction() {
        ChristmasWorldWritePermit.run(() -> assertTrue(ChristmasWorldWritePermit.isActive()));
        assertFalse(ChristmasWorldWritePermit.isActive());
    }

    @Test
    void permitIsRemovedWhenActionThrows() {
        assertThrows(IllegalStateException.class, () -> ChristmasWorldWritePermit.run(() -> {
            assertTrue(ChristmasWorldWritePermit.isActive());
            throw new IllegalStateException("expected test failure");
        }));
        assertFalse(ChristmasWorldWritePermit.isActive());
    }

    @Test
    void nestedPermitDoesNotClearOuterPermit() {
        ChristmasWorldWritePermit.run(() -> {
            assertTrue(ChristmasWorldWritePermit.isActive());
            ChristmasWorldWritePermit.run(() -> assertTrue(ChristmasWorldWritePermit.isActive()));
            assertTrue(ChristmasWorldWritePermit.isActive());
        });
        assertFalse(ChristmasWorldWritePermit.isActive());
    }
}
