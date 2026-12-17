package com.forgemagic.companion

import android.content.Context
import kotlin.math.roundToInt

/**
 * Per-device HUD layout. Positions are normalized to the usable display area,
 * so the same layout survives resolution and density changes.
 */
internal class HudLayoutStore(context: Context) {
    data class Item(val x: Float, val y: Float, val widthDp: Int)

    private val prefs = context.getSharedPreferences("forge_hud_layout", Context.MODE_PRIVATE)

    fun load(key: String, defaultX: Float, defaultY: Float, defaultWidthDp: Int): Item =
        Item(
            prefs.getFloat("${key}_x", defaultX).coerceIn(0f, 1f),
            prefs.getFloat("${key}_y", defaultY).coerceIn(0f, 1f),
            prefs.getInt("${key}_width", defaultWidthDp).coerceIn(36, 420)
        )

    fun save(key: String, item: Item) {
        prefs.edit()
            .putFloat("${key}_x", item.x.coerceIn(0f, 1f))
            .putFloat("${key}_y", item.y.coerceIn(0f, 1f))
            .putInt("${key}_width", item.widthDp.coerceIn(44, 420))
            .apply()
    }

    fun reset() {
        prefs.edit().clear().apply()
    }
}