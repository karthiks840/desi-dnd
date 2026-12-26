package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey

/**
 * Per-session mutable state for blueprint entities (obstacles, exits, nodes...).
 * `state` is a free-form string ("OPEN", "SEALED", "BROKEN"...); `progress_count`
 * backs COUNTDOWN_THRESHOLD rules until attempts_required players pass.
 */
@Entity(
    tableName = "session_entity_states",
    primaryKeys = ["session_id", "entity_type", "entity_id"],
    foreignKeys = [
        ForeignKey(
            entity = Session::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SessionEntityState(
    @ColumnInfo(name = "session_id") val sessionId: Long,
    /** Blueprint table this row tracks, e.g. "OBSTACLE", "NODE_EXIT". */
    @ColumnInfo(name = "entity_type") val entityType: String,
    /** PK of the tracked blueprint row. */
    @ColumnInfo(name = "entity_id") val entityId: Long,
    val state: String,
    @ColumnInfo(name = "progress_count") val progressCount: Int = 0,
)