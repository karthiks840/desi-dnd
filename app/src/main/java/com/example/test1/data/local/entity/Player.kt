package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** A person playing in one or more sessions. */
@Entity(tableName = "players")
data class Player(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "display_name") val displayName: String,
    /** BCP-47 language tag for TTS, e.g. "kn-IN", "hi-IN", "ta-IN", "en-IN". */
    @ColumnInfo(name = "preferred_language") val preferredLanguage: String = "en-IN",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
)