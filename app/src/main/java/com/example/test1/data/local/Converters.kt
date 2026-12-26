package com.example.test1.data.local

import androidx.room.TypeConverter
import kotlinx.serialization.json.Json

/**
 * Database-wide type converters (registered on [AppDatabase]).
 *
 * `node_exits.trigger_keywords` is persisted as a strict JSON array of strings.
 * Decoding is defensive: blank/missing values degrade to an empty keyword list
 * instead of crashing a live table.
 */
object Converters {

    @TypeConverter
    fun stringListToJson(value: List<String>?): String? =
        value?.let { Json.encodeToString(it) }

    @TypeConverter
    fun jsonToStringList(value: String?): List<String> =
        value
            ?.takeIf { it.isNotBlank() }
            ?.let { Json.decodeFromString<List<String>>(it) }
            ?: emptyList()
}