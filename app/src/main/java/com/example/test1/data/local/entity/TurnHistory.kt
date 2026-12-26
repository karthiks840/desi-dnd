package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Immutable audit trail of every turn: what the player said, which exit matched,
 * the dice outcome, the narration spoken, and the state delta applied.
 * Written exactly once per turn inside the orchestrator transaction.
 */
@Entity(
    tableName = "turn_history",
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
            entity = StoryNode::class,
            parentColumns = ["id"],
            childColumns = ["node_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = NodeExit::class,
            parentColumns = ["id"],
            childColumns = ["matched_exit_id"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["session_id", "turn_number"], unique = true),
        Index("node_id"),
        Index("matched_exit_id"),
        Index("player_id"),
    ],
)
data class TurnHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "session_id") val sessionId: Long,
    @ColumnInfo(name = "turn_number") val turnNumber: Int,
    @ColumnInfo(name = "player_id") val playerId: Long,
    @ColumnInfo(name = "node_id") val nodeId: Long? = null,
    /** Raw STT transcript (or CUSTOM_INVESTIGATE free text) of the player's utterance. */
    @ColumnInfo(name = "player_action") val playerAction: String,
    @ColumnInfo(name = "matched_exit_id") val matchedExitId: Long? = null,
    /** Human/DM-readable dice outcome, e.g. "d20=14 +STR 3 >= 12: success". */
    @ColumnInfo(name = "dice_roll_summary") val diceRollSummary: String? = null,
    /** The 2-3 sentence narration actually spoken to the table. */
    @ColumnInfo(name = "dm_narration") val dmNarration: String? = null,
    /** JSON object of everything this turn changed (hp, inventory, entity states...). */
    @ColumnInfo(name = "state_delta_json") val stateDeltaJson: String = "{}",
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
)