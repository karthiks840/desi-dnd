package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Membership join: which players sit at which seat of a session. */
@Entity(
    tableName = "player_in_session",
    primaryKeys = ["session_id", "player_id"],
    foreignKeys = [
        ForeignKey(
            entity = Session::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = Player::class,
            parentColumns = ["id"],
            childColumns = ["player_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("player_id")],
)
data class PlayerInSession(
    @ColumnInfo(name = "session_id") val sessionId: Long,
    @ColumnInfo(name = "player_id") val playerId: Long,
    /** Seat order for the pass-and-play turn cycle. */
    @ColumnInfo(name = "turn_order") val turnOrder: Int,
    @ColumnInfo(name = "joined_at") val joinedAt: Long = System.currentTimeMillis(),
)