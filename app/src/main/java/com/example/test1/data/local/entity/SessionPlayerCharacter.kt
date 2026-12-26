package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A player's live character inside one session: stats copied from the
 * blueprint [CharacterClass], plus per-playthrough HP/karma/ability state.
 */
@Entity(
    tableName = "session_player_characters",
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
        ForeignKey(
            entity = CharacterClass::class,
            parentColumns = ["id"],
            childColumns = ["character_id"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("character_id"), Index("player_id")],
)
data class SessionPlayerCharacter(
    @ColumnInfo(name = "session_id") val sessionId: Long,
    @ColumnInfo(name = "player_id") val playerId: Long,
    /** Blueprint class this hero is built from. */
    @ColumnInfo(name = "character_id") val characterId: Long,
    /** Player-chosen hero name (flavor lives here, never in code identifiers). */
    @ColumnInfo(name = "hero_name") val heroName: String,
    val hp: Int,
    @ColumnInfo(name = "max_hp") val maxHp: Int,
    val strength: Int,
    val wisdom: Int,
    val charisma: Int,
    /** Moral/spiritual standing; swung by narrative choices and ability use. */
    val karma: Int = 0,
    @ColumnInfo(name = "ability_uses_left") val abilityUsesLeft: Int = 0,
    @ColumnInfo(name = "is_alive") val isAlive: Boolean = true,
)