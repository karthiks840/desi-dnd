package com.jt.dnd.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase
import com.jt.dnd.data.local.dao.CharacterClassDao
import com.jt.dnd.data.local.dao.GenerationJobDao
import com.jt.dnd.data.local.dao.NodeExitDao
import com.jt.dnd.data.local.dao.ObstacleDao
import com.jt.dnd.data.local.dao.PathwayDao
import com.jt.dnd.data.local.dao.PlayerDao
import com.jt.dnd.data.local.dao.PlayerInSessionDao
import com.jt.dnd.data.local.dao.SessionDao
import com.jt.dnd.data.local.dao.SessionEntityStateDao
import com.jt.dnd.data.local.dao.SessionInventoryDao
import com.jt.dnd.data.local.dao.SessionPlayerCharacterDao
import com.jt.dnd.data.local.dao.StoryDao
import com.jt.dnd.data.local.dao.StoryNodeDao
import com.jt.dnd.data.local.dao.TreasureDao
import com.jt.dnd.data.local.dao.TurnHistoryDao
import com.jt.dnd.data.local.entity.CharacterClass
import com.jt.dnd.data.local.entity.GenerationJob
import com.jt.dnd.data.local.entity.NodeExit
import com.jt.dnd.data.local.entity.Obstacle
import com.jt.dnd.data.local.entity.Pathway
import com.jt.dnd.data.local.entity.Player
import com.jt.dnd.data.local.entity.PlayerInSession
import com.jt.dnd.data.local.entity.Session
import com.jt.dnd.data.local.entity.SessionEntityState
import com.jt.dnd.data.local.entity.SessionInventory
import com.jt.dnd.data.local.entity.SessionPlayerCharacter
import com.jt.dnd.data.local.entity.Story
import com.jt.dnd.data.local.entity.StoryNode
import com.jt.dnd.data.local.entity.Treasure
import com.jt.dnd.data.local.entity.TurnHistory

/**
 * Single source of truth for Dharma & Dice.
 *
 * Two layers share one database:
 *  - Blueprint layer (stories, nodes, exits, pathways, obstacles, treasures,
 *    character classes, generation jobs) is read-only during play.
 *  - Session layer (players, sessions, memberships, hero stats, entity states,
 *    inventory, turn history) is fresh per group and holds every mutation.
 *
 * `PRAGMA foreign_keys = ON` is enforced per-connection via [foreignKeyCallback].
 */
@Database(
    entities = [
        // Blueprint layer
        Story::class,
        StoryNode::class,
        Obstacle::class,
        NodeExit::class,
        Pathway::class,
        Treasure::class,
        CharacterClass::class,
        GenerationJob::class,
        // Session layer
        Player::class,
        Session::class,
        PlayerInSession::class,
        SessionPlayerCharacter::class,
        SessionEntityState::class,
        SessionInventory::class,
        TurnHistory::class,
    ],
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun storyDao(): StoryDao
    abstract fun storyNodeDao(): StoryNodeDao
    abstract fun obstacleDao(): ObstacleDao
    abstract fun nodeExitDao(): NodeExitDao
    abstract fun pathwayDao(): PathwayDao
    abstract fun treasureDao(): TreasureDao
    abstract fun characterClassDao(): CharacterClassDao
    abstract fun generationJobDao(): GenerationJobDao
    abstract fun playerDao(): PlayerDao
    abstract fun sessionDao(): SessionDao
    abstract fun playerInSessionDao(): PlayerInSessionDao
    abstract fun sessionPlayerCharacterDao(): SessionPlayerCharacterDao
    abstract fun sessionEntityStateDao(): SessionEntityStateDao
    abstract fun sessionInventoryDao(): SessionInventoryDao
    abstract fun turnHistoryDao(): TurnHistoryDao

    companion object {
        private const val DATABASE_NAME = "dharma_dice.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE
                    ?: Room.databaseBuilder(
                        context.applicationContext,
                        AppDatabase::class.java,
                        DATABASE_NAME,
                    )
                        .addCallback(foreignKeyCallback)
                        .setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)
                        // Dev-only safety net: schema changes during early
                        // deliverables wipe local data instead of crashing on
                        // unvalidated migrations. Replace with real migrations
                        // before any public release.
                        .fallbackToDestructiveMigration(dropAllTables = true)
                        .build()
                        .also { INSTANCE = it }
            }

        /** foreign_keys is per-connection; re-arm it every time a connection opens. */
        private val foreignKeyCallback = object : RoomDatabase.Callback() {
            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                db.execSQL("PRAGMA foreign_keys = ON")
            }
        }
    }
}