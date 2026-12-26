package com.example.test1.data.repository

import androidx.room.withTransaction
import com.example.test1.data.local.AppDatabase
import com.example.test1.data.local.entity.GenerationJob
import com.example.test1.data.local.entity.SessionInventory
import com.example.test1.data.local.entity.TurnHistory
import com.example.test1.game.turn.TurnDelta
import com.example.test1.game.turn.TurnStore
import com.example.test1.model.GenStatus
import com.example.test1.model.JobType

/**
 * Room-backed [TurnStore]. Every in-game mutation funnels through
 * [applyTurn], which runs inside a single Room transaction (KTX
 * `withTransaction` — note that `@Transaction` on a non-DAO class is a
 * no-op) so HP, entity states, the playhead, inventory and the audit row
 * commit together or not at all.
 *
 * Reads delegate straight to the DAOs; the blueprint tables are only ever
 * read here (they are immutable during play).
 */
class RoomTurnStore(
    private val database: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) : TurnStore {

    override suspend fun getSession(sessionId: Long) =
        database.sessionDao().getById(sessionId)

    override suspend fun getNode(nodeId: Long) =
        database.storyNodeDao().getById(nodeId)

    override suspend fun getExitsForNode(nodeId: Long) =
        database.nodeExitDao().getExitsForNode(nodeId)

    override suspend fun getPathwayForExit(exitId: Long) =
        database.pathwayDao().getByExitId(exitId)

    override suspend fun getTreasuresForNode(nodeId: Long) =
        database.treasureDao().getForNode(nodeId)

    override suspend fun getCharacter(sessionId: Long, playerId: Long) =
        database.sessionPlayerCharacterDao().getBySessionAndPlayer(sessionId, playerId)

    override suspend fun getEntityState(sessionId: Long, entityType: String, entityId: Long) =
        database.sessionEntityStateDao().get(sessionId, entityType, entityId)

    override suspend fun getOwnedTreasureIds(sessionId: Long, playerId: Long): Set<Long> =
        database.sessionInventoryDao().getForPlayer(sessionId, playerId)
            .map { it.treasureId }
            .toSet()

    override suspend fun getRecentTurns(sessionId: Long, limit: Int) =
        database.turnHistoryDao().getRecentTurns(sessionId, limit)

    override suspend fun applyTurn(delta: TurnDelta): Int =
        database.withTransaction {
            // 1. Hero HP + aliveness first, so the audit row never observes stale HP.
            delta.newStateHp?.let { hp ->
                database.sessionPlayerCharacterDao().updateHp(delta.sessionId, delta.playerId, hp)
                if (delta.heroDied) {
                    database.sessionPlayerCharacterDao().updateAlive(delta.sessionId, delta.playerId, false)
                }
            }

            // 2. Mutable blueprint-entity state ("the gate is broken", "2 more pushes").
            delta.entityStateWrites.forEach { write ->
                database.sessionEntityStateDao().upsert(write)
            }

            // 3. Advance the playhead — the only sanctioned writer of current_node_id.
            delta.movedToNodeId?.let { nodeId ->
                database.sessionDao().updateCurrentNode(delta.sessionId, nodeId, clock())
                // Queue scene art for the arrived node and its immediate
                // neighbours (one step ahead). Pure DB writes — the worker
                // loop picks the jobs up later, so narration/TTS never wait.
                queueSceneArt(delta.sessionId, nodeId)
            }

            // 4. Treasure pickup on arrival (deduped against what the hero carries).
            val inventoryDao = database.sessionInventoryDao()
            delta.treasurePickups.forEach { treasureId ->
                val existing = inventoryDao.getEntry(delta.sessionId, delta.playerId, treasureId)
                if (existing == null) {
                    inventoryDao.upsert(
                        SessionInventory(
                            sessionId = delta.sessionId,
                            playerId = delta.playerId,
                            treasureId = treasureId,
                            quantity = 1,
                        ),
                    )
                }
            }

            // 5. Immutable audit row. turn_number is derived INSIDE the transaction
            //    so concurrent turns can never claim the same number.
            val turnNumber = database.turnHistoryDao().countTurns(delta.sessionId) + 1
            database.turnHistoryDao().insert(
                TurnHistory(
                    sessionId = delta.sessionId,
                    turnNumber = turnNumber,
                    playerId = delta.playerId,
                    nodeId = delta.sceneNodeId,
                    playerAction = delta.playerAction,
                    matchedExitId = delta.matchedExitId,
                    diceRollSummary = delta.diceRollSummary,
                    dmNarration = delta.dmNarration,
                    stateDeltaJson = delta.stateDeltaJson,
                ),
            )
            turnNumber
        }

    /**
     * Queue scene-art jobs for the node the hero just reached and its
     * immediate neighbours (one hop ahead, so the next exits are already
     * painted when the party walks on). Runs inside the turn transaction —
     * pure indexed INSERTs, never a network call — and dedupes against
     * active jobs so re-visits never stack duplicates. A missing story row
     * (should never happen) just skips the art silently.
     */
    private suspend fun queueSceneArt(sessionId: Long, nodeId: Long) {
        val storyId = database.sessionDao().getById(sessionId)?.storyId ?: return
        val targets = buildList {
            add(nodeId)
            database.pathwayDao().getFromNode(nodeId).forEach { add(it.toNodeId) }
        }.distinct()
        targets.forEach { target ->
            val alreadyQueued = database.generationJobDao().countActiveImageJobs(storyId, target) > 0
            if (!alreadyQueued) {
                database.generationJobDao().insert(
                    GenerationJob(
                        storyId = storyId,
                        jobType = JobType.FILL_NODE_IMAGE,
                        fromMainNodeId = target,
                        status = GenStatus.PENDING,
                        updatedAt = clock(),
                    ),
                )
            }
        }
    }
}
