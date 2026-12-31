package com.fantasyidler.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Keys for [Player.featureState]. One key per feature, never reused or renamed: a key is
 * the feature's save format, the same way a PlayerFlags @SerialName is.
 */
object FeatureKeys {
    /** Hard Mode dungeon ladder, Tempering and Awakened bosses. */
    const val HARD_MODE = "hard_mode"
    /** Saved Blueprints and their runs. */
    const val BLUEPRINTS = "blueprints"
    /** Repeat runs a death or loss cancelled, until the collect summary reports them. */
    const val REPEAT_STOPPED = "repeat_stopped"
    /** Cosmetic hats: crowns found and the one worn. */
    const val HATS = "hats"
}

/**
 * Per-feature player state, stored as one JSON object in [Player.featureState]: each top-level
 * key holds one feature's own @Serializable class. PlayerFlags hit the JVM's 255-parameter
 * constructor limit, so new player state lives here instead; every feature class has its own
 * budget and the map takes any number of keys.
 *
 * Reads decode only the requested key and writes replace only that key, so a feature can't
 * disturb another feature's data, and keys this build doesn't know survive untouched. A value
 * that fails to decode reads as its default, but [update] refuses to write over it, so a bad
 * blob is never silently replaced with defaults.
 */
object FeatureState {
    const val EMPTY = "{}"

    fun isEmpty(raw: String): Boolean = raw.isBlank() || raw == EMPTY

    fun <T> read(json: Json, raw: String, key: String, serializer: KSerializer<T>, default: T): T {
        val element = parse(json, raw)?.get(key) ?: return default
        return try { json.decodeFromJsonElement(serializer, element) } catch (_: Exception) { default }
    }

    /**
     * Returns [raw] with [key] replaced by [transform] of its current value, [raw] itself when
     * nothing changed, or null when [raw] or the stored value can't be decoded (nothing written).
     */
    fun <T> update(
        json: Json,
        raw: String,
        key: String,
        serializer: KSerializer<T>,
        default: T,
        transform: (T) -> T,
    ): String? {
        val root = parse(json, raw) ?: return null
        val current = root[key]?.let {
            try { json.decodeFromJsonElement(serializer, it) } catch (_: Exception) { return null }
        } ?: default
        val updated = transform(current)
        if (updated == current) return raw
        val merged: Map<String, JsonElement> = root + (key to json.encodeToJsonElement(serializer, updated))
        return json.encodeToString(JsonObject.serializer(), JsonObject(merged))
    }

    private fun parse(json: Json, raw: String): JsonObject? =
        if (isEmpty(raw)) JsonObject(emptyMap())
        else try { json.parseToJsonElement(raw).jsonObject } catch (_: Exception) { null }
}
