package com.example.test1.game.turn

import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Session
import com.example.test1.data.local.entity.SessionEntityState
import com.example.test1.data.local.entity.SessionPlayerCharacter
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.data.local.entity.TurnHistory

/**
 * Persistence port for [TurnOrchestrator].
 *
 * Reads happen before any dice are rolled; every mutation funnels through the
 * single [applyTurn] transaction so a turn can never half-commit. Production
 * implementation: `RoomTurnStore`; unit tests use an in-memory fake.
 */
interface TurnStore {

    suspend fun getSession(sessionId: Long): Session?

    suspend fun getNode(nodeId: Long): StoryNode?

    suspend fun getExitsForNode(nodeId: Long): List<NodeExit>

    suspend fun getPathwayForExit(exitId: Long): Pathway?

    suspend fun getTreasuresForNode(nodeId: Long): List<Treasure>

    suspend fun getCharacter(sessionId: Long, playerId: Long): SessionPlayerCharacter?

    suspend fun getEntityState(sessionId: Long, entityType: String, entityId: Long): SessionEntityState?

    /** Treasure ids the player already carries (pickup dedupe). */
    suspend fun getOwnedTreasureIds(sessionId: Long, playerId: Long): Set<Long>

    /** Newest-first audit rows, used to give the narration model scene continuity. */
    suspend fun getRecentTurns(sessionId: Long, limit: Int): List<TurnHistory>

    /**
     * The ONE write path: applies [delta] atomically (HP/aliveness, entity
     * states, playhead, treasure pickups, `turn_history` row) and returns the
     * turn number assigned inside the transaction — `count + 1`, so the
     * unique `(session_id, turn_number)` index makes double-writes impossible.
     */
    suspend fun applyTurn(delta: TurnDelta): Int
}
