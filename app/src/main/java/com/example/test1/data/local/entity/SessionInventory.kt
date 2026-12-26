package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Items a player carries in a session (blueprint treasures are never mutated here). */
@Entity(
    tableName = "session_inventory",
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
        ForeignKey(
            entity = Treasure::class,
            parentColumns = ["id"],
            childColumns = ["treasure_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("session_id"),
        Index("player_id"),
        Index("treasure_id"),
        Index(value = ["session_id", "player_id", "treasure_id"], unique = true),
    ],
)
data class SessionInventory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "session_id") val sessionId: Long,
    @ColumnInfo(name = "player_id") val playerId: Long,
    @ColumnInfo(name = "treasure_id") val treasureId: Long,
    val quantity: Int = 1,
    @ColumnInfo(name = "is_equipped") val isEquipped: Boolean = false,
)