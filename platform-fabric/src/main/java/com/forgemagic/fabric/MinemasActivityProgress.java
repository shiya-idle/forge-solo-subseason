package com.forgemagic.fabric;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

/** Pure event rules for route-matched parcels and typed gingerbread recipes. */
final class MinemasActivityProgress {
    private static final Map<String, Map<String, Integer>> RECIPES = Map.of(
            "house", Map.of("flour", 2, "sugar", 1, "spice", 1),
            "cookie", Map.of("flour", 1, "sugar", 1, "icing", 1),
            "star", Map.of("sugar", 1, "spice", 1, "icing", 1)
    );

    private final Map<String, Integer> parcelsByRoute = new HashMap<>();
    private final Map<String, Integer> ingredients = new HashMap<>();

    boolean collectParcel(String routeId) {
        if (!validId(routeId)) return false;
        int carried = parcelsByRoute.getOrDefault(routeId, 0);
        if (carried >= 5 || totalParcels() >= 5) return false;
        parcelsByRoute.put(routeId, carried + 1);
        return true;
    }

    boolean deliverParcel(String routeId) {
        int carried = parcelsByRoute.getOrDefault(routeId, 0);
        if (carried < 1) return false;
        if (carried == 1) parcelsByRoute.remove(routeId);
        else parcelsByRoute.put(routeId, carried - 1);
        return true;
    }

    boolean addIngredient(String ingredient) {
        if (!RECIPES.values().stream().anyMatch(recipe -> recipe.containsKey(ingredient))) return false;
        int count = ingredients.getOrDefault(ingredient, 0);
        if (count >= 12 || totalIngredients() >= 24) return false;
        ingredients.put(ingredient, count + 1);
        return true;
    }

    boolean craft(String recipeId) {
        Map<String, Integer> recipe = RECIPES.get(recipeId);
        if (recipe == null) return false;
        for (Map.Entry<String, Integer> item : recipe.entrySet()) {
            if (ingredients.getOrDefault(item.getKey(), 0) < item.getValue()) return false;
        }
        recipe.forEach((ingredient, amount) -> {
            int remaining = ingredients.get(ingredient) - amount;
            if (remaining == 0) ingredients.remove(ingredient);
            else ingredients.put(ingredient, remaining);
        });
        return true;
    }

    int totalParcels() {
        return parcelsByRoute.values().stream().mapToInt(Integer::intValue).sum();
    }

    int totalIngredients() {
        return ingredients.values().stream().mapToInt(Integer::intValue).sum();
    }

    void save(Properties properties, String prefix) {
        parcelsByRoute.forEach((route, count) -> properties.setProperty(prefix + "parcel." + route, Integer.toString(count)));
        ingredients.forEach((ingredient, count) -> properties.setProperty(prefix + "ingredient." + ingredient, Integer.toString(count)));
    }

    void load(Properties properties, String prefix) {
        parcelsByRoute.clear();
        ingredients.clear();
        for (String key : new java.util.TreeSet<>(properties.stringPropertyNames())) {
            if (!key.startsWith(prefix)) continue;
            String suffix = key.substring(prefix.length());
            try {
                int count = Integer.parseInt(properties.getProperty(key));
                if (count < 1 || count > 24) continue;
                if (suffix.startsWith("parcel.")) {
                    String route = suffix.substring(7);
                    if (validId(route) && totalParcels() + count <= 5) parcelsByRoute.put(route, count);
                } else if (suffix.startsWith("ingredient.")) {
                    String ingredient = suffix.substring(11);
                    if (RECIPES.values().stream().anyMatch(recipe -> recipe.containsKey(ingredient))
                            && count <= 12 && totalIngredients() + count <= 24) {
                        ingredients.put(ingredient, count);
                    }
                }
            } catch (NumberFormatException ignored) {
                // Ignore a malformed counter without invalidating other player progress.
            }
        }
    }

    private static boolean validId(String value) {
        return value != null && value.matches("[a-z0-9_-]{1,32}");
    }
}
