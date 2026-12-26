package com.forgemagic.fabric;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class MinemasActivityProgressTest {
    @Test
    void parcelsMustBeDeliveredToTheirMatchingRoute() {
        MinemasActivityProgress progress = new MinemasActivityProgress();
        assertTrue(progress.collectParcel("north"));
        assertFalse(progress.deliverParcel("south"));
        assertTrue(progress.deliverParcel("north"));
        assertFalse(progress.deliverParcel("north"));
        assertEquals(0, progress.totalParcels());
    }

    @Test
    void parcelCarryLimitIsFiveAcrossRoutes() {
        MinemasActivityProgress progress = new MinemasActivityProgress();
        for (int i = 0; i < 5; i++) assertTrue(progress.collectParcel("route" + i));
        assertFalse(progress.collectParcel("overflow"));
        assertEquals(5, progress.totalParcels());
    }

    @Test
    void typedRecipesConsumeOnlyTheirRequiredIngredients() {
        MinemasActivityProgress progress = new MinemasActivityProgress();
        assertTrue(progress.addIngredient("flour"));
        assertTrue(progress.addIngredient("flour"));
        assertTrue(progress.addIngredient("sugar"));
        assertFalse(progress.craft("house"));
        assertTrue(progress.addIngredient("spice"));
        assertTrue(progress.craft("house"));
        assertEquals(0, progress.totalIngredients());
        assertFalse(progress.craft("house"));
    }

    @Test
    void ingredientTypesAndRecipesAreValidated() {
        MinemasActivityProgress progress = new MinemasActivityProgress();
        assertFalse(progress.addIngredient("diamond"));
        assertFalse(progress.craft("unknown"));
        assertTrue(progress.addIngredient("flour"));
        assertTrue(progress.addIngredient("sugar"));
        assertTrue(progress.addIngredient("icing"));
        assertTrue(progress.craft("cookie"));
    }

    @Test
    void routeAndIngredientInventorySurvivePropertiesPersistence() {
        MinemasActivityProgress original = new MinemasActivityProgress();
        assertTrue(original.collectParcel("market"));
        assertTrue(original.addIngredient("flour"));
        assertTrue(original.addIngredient("icing"));

        Properties properties = new Properties();
        original.save(properties, "p.activity.");
        MinemasActivityProgress restored = new MinemasActivityProgress();
        restored.load(properties, "p.activity.");

        assertEquals(1, restored.totalParcels());
        assertEquals(2, restored.totalIngredients());
        assertTrue(restored.deliverParcel("market"));
    }

    @Test
    void malformedCountersAreIgnoredAndCapsAreEnforcedOnLoad() {
        Properties properties = new Properties();
        properties.setProperty("p.parcel.one", "99");
        properties.setProperty("p.parcel.two", "broken");
        properties.setProperty("p.ingredient.flour", "13");
        properties.setProperty("p.ingredient.sugar", "2");

        MinemasActivityProgress restored = new MinemasActivityProgress();
        restored.load(properties, "p.");
        assertEquals(0, restored.totalParcels());
        assertEquals(2, restored.totalIngredients());
    }
}
