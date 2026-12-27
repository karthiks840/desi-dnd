package com.example.test1.data.local.seed

import androidx.room.withTransaction
import com.example.test1.data.local.AppDatabase
import com.example.test1.data.local.entity.CharacterClass
import com.example.test1.data.local.entity.NodeExit
import com.example.test1.data.local.entity.Obstacle
import com.example.test1.data.local.entity.Pathway
import com.example.test1.data.local.entity.Story
import com.example.test1.data.local.entity.StoryNode
import com.example.test1.data.local.entity.Treasure
import com.example.test1.model.DamageFormulas
import com.example.test1.model.GenStatus
import com.example.test1.model.ItemType
import com.example.test1.model.NodeTier
import com.example.test1.model.NodeType
import com.example.test1.model.ObstacleType
import com.example.test1.model.OnFailBehaviors
import com.example.test1.model.RuleType
import com.example.test1.model.StatType

/**
 * Idempotent first-run seeding. English RPG vocabulary lives in schema-level
 * data (class names, stats, abilities); Indian flavour lives only in story
 * text, names, and settings — never in identifiers.
 */
object DemoContentSeeder {

    suspend fun seedIfEmpty(db: AppDatabase) {
        seedCharacterClasses(db)
        seedDemoStory(db)
    }

    // ---------------------------------------------------------------- classes

    private suspend fun seedCharacterClasses(db: AppDatabase) {
        val dao = db.characterClassDao()
        if (dao.countClasses() > 0) return
        dao.insertAll(listOf(WARRIOR, HEALER, SPY, SCHOLAR))
    }

    private val WARRIOR = CharacterClass(
        className = "Warrior",
        description = "Front-line protector who shrugs off blows that would drop others.",
        baseHp = 32,
        baseStrength = 4,
        baseWisdom = 2,
        baseCharisma = 2,
        abilityName = "Unbreakable",
        abilityDescription = "Brace against the next blow: halve the damage you would take.",
        abilityStat = StatType.STRENGTH,
        abilityUsesPerSession = 1,
    )

    private val HEALER = CharacterClass(
        className = "Healer",
        description = "Keeps the party standing with remedies and steady hands.",
        baseHp = 24,
        baseStrength = 2,
        baseWisdom = 4,
        baseCharisma = 3,
        abilityName = "Mending Light",
        abilityDescription = "Restore 1d8 HP to one ally in your scene.",
        abilityStat = StatType.WISDOM,
        abilityUsesPerSession = 2,
    )

    private val SPY = CharacterClass(
        className = "Spy",
        description = "Slips past hazards and talks past trouble.",
        baseHp = 22,
        baseStrength = 2,
        baseWisdom = 3,
        baseCharisma = 4,
        abilityName = "Vanish",
        abilityDescription = "Escape one hazard unharmed, unnoticed.",
        abilityStat = StatType.CHARISMA,
        abilityUsesPerSession = 1,
    )

    private val SCHOLAR = CharacterClass(
        className = "Scholar",
        description = "Reads the world like a text; knows when to ask for help.",
        baseHp = 20,
        baseStrength = 1,
        baseWisdom = 5,
        baseCharisma = 3,
        abilityName = "Second Sight",
        abilityDescription = "Ask the Dungeon Master for one honest hint about the current obstacle.",
        abilityStat = StatType.WISDOM,
        abilityUsesPerSession = 2,
    )

    // ------------------------------------------------------------- demo story

    /**
     * Fallback story so the app is playable with zero network calls.
     * 3 MAIN nodes, 5 exits (2 NONE / 1 THRESHOLD / 1 CLOSEST_TO / 1 NONE),
     * 4 pathways, 1 obstacle, 1 treasure — a compact showcase of every
     * blueprint feature without front-loading hazards.
     */
    private suspend fun seedDemoStory(db: AppDatabase) {
        val storyDao = db.storyDao()
        if (storyDao.countStories() > 0) return

        db.withTransaction {
            val nodeDao = db.storyNodeDao()
            val obstacleDao = db.obstacleDao()
            val exitDao = db.nodeExitDao()
            val pathwayDao = db.pathwayDao()
            val treasureDao = db.treasureDao()

            val storyId = storyDao.insert(
                Story(
                    title = "The Lamp of Naimisha",
                    setting = "Ancient India — a land of lakes and forests where sages still walk the roads.",
                    backstory = "A drought has shrunk the lake below the hermitage, and the Naimisha lamp — " +
                        "the flame that has never gone out — is fading, and with it the rains. Word travels " +
                        "of a lamp that can be rekindled in the hermit's grove, past the rotted bridge on " +
                        "the old deer trail.",
                ),
            )

            val shrineNodeId = nodeDao.insert(
                StoryNode(
                    storyId = storyId,
                    nodeTier = NodeTier.MAIN,
                    sequenceOrder = 1,
                    title = "The Crossroads Shrine",
                    sceneDescription = "Dusk. A stone shrine crackles at a fork in the road, its brass lamp " +
                        "nearly dark. Deer prints cut through the dust toward a forest path; a mossy " +
                        "inscription glints at its base.",
                    nodeType = NodeType.OPENING,
                    genStatus = GenStatus.READY,
                ),
            )

            val bridgeNodeId = nodeDao.insert(
                StoryNode(
                    storyId = storyId,
                    nodeTier = NodeTier.MAIN,
                    sequenceOrder = 2,
                    title = "The Rotted Bridge",
                    sceneDescription = "The deer trail ends at a gorge. A bridge of living roots — half of it " +
                        "rotted away — sways over roaring water. Fireflies on the far bank mark a hidden path.",
                    nodeType = NodeType.CHALLENGE,
                    genStatus = GenStatus.READY,
                ),
            )

            val groveNodeId = nodeDao.insert(
                StoryNode(
                    storyId = storyId,
                    nodeTier = NodeTier.MAIN,
                    sequenceOrder = 3,
                    title = "The Hermit's Grove",
                    sceneDescription = "Beyond the gorge lies a silent grove. An old hermit feeds ghee to a " +
                        "dying flame — the last ember of the Naimisha lamp. He does not look up. 'Carry it " +
                        "back,' he says, 'or the rains forget us.'",
                    nodeType = NodeType.DISCOVERY,
                    genStatus = GenStatus.READY,
                ),
            )

            val bridgeObstacleId = obstacleDao.insert(
                Obstacle(
                    storyId = storyId,
                    name = "The Rotted Root Bridge",
                    description = "A rope-and-root bridge over a roaring gorge; the middle planks are rotten " +
                        "and the hand-ropes fray under a grip.",
                    obstacleType = ObstacleType.PHYSICAL,
                ),
            )

            // Node 1 exits — both safe, both lead to the bridge.
            val deerTrailExitId = exitDao.insert(
                NodeExit(
                    storyId = storyId,
                    nodeId = shrineNodeId,
                    label = "Follow the deer trail",
                    physicalCue = "Take the dusty path into the forest.",
                    triggerKeywords = listOf("deer", "trail", "follow", "forest", "path", "go"),
                    ruleType = RuleType.NONE,
                ),
            )
            val inscriptionExitId = exitDao.insert(
                NodeExit(
                    storyId = storyId,
                    nodeId = shrineNodeId,
                    label = "Read the mossy inscription",
                    physicalCue = "Kneel and trace the old letters at the shrine's base.",
                    triggerKeywords = listOf("inscription", "read", "shrine", "pray", "letters"),
                    ruleType = RuleType.NONE,
                ),
            )

            // Node 2 exits — the two hazards of the demo, both lead to the grove.
            val crossBridgeExitId = exitDao.insert(
                NodeExit(
                    storyId = storyId,
                    nodeId = bridgeNodeId,
                    label = "Cross the root bridge",
                    physicalCue = "Grip the frayed rope and step onto the swaying roots.",
                    triggerKeywords = listOf("bridge", "cross", "rope", "roots", "walk"),
                    obstacleId = bridgeObstacleId,
                    ruleType = RuleType.THRESHOLD,
                    statUsed = StatType.STRENGTH,
                    targetValue = 11,
                    attemptsRequired = 1,
                    damageFormula = DamageFormulas.FIXED_1D6,
                    onFailBehavior = OnFailBehaviors.DAMAGE,
                ),
            )
            val plankExitId = exitDao.insert(
                NodeExit(
                    storyId = storyId,
                    nodeId = bridgeNodeId,
                    label = "Balance on the loose plank",
                    physicalCue = "Time your leap onto the plank that rocks over the water.",
                    triggerKeywords = listOf("plank", "balance", "leap", "jump"),
                    obstacleId = bridgeObstacleId,
                    ruleType = RuleType.CLOSEST_TO,
                    statUsed = StatType.STRENGTH,
                    targetValue = 13,
                    damageFormula = DamageFormulas.DIFF_FROM_TARGET,
                    onFailBehavior = OnFailBehaviors.DAMAGE,
                ),
            )

            // Node 3 exit — terminal flavour; no pathway (demo ends here).
            exitDao.insert(
                NodeExit(
                    storyId = storyId,
                    nodeId = groveNodeId,
                    label = "Ask the hermit about the lamp",
                    physicalCue = "Approach the fire and speak.",
                    triggerKeywords = listOf("hermit", "lamp", "ask", "talk", "flame"),
                    ruleType = RuleType.NONE,
                ),
            )

            pathwayDao.insert(
                Pathway(
                    storyId = storyId,
                    fromNodeId = shrineNodeId,
                    toNodeId = bridgeNodeId,
                    exitId = deerTrailExitId,
                    description = "The deer trail winds down to the gorge.",
                    ruleType = RuleType.NONE,
                ),
            )
            pathwayDao.insert(
                Pathway(
                    storyId = storyId,
                    fromNodeId = shrineNodeId,
                    toNodeId = bridgeNodeId,
                    exitId = inscriptionExitId,
                    description = "The inscription points the way: cross where the roots groan.",
                    ruleType = RuleType.NONE,
                ),
            )
            pathwayDao.insert(
                Pathway(
                    storyId = storyId,
                    fromNodeId = bridgeNodeId,
                    toNodeId = groveNodeId,
                    exitId = crossBridgeExitId,
                    description = "Across the bridge, fireflies light the path to the grove.",
                    ruleType = RuleType.NONE,
                ),
            )
            pathwayDao.insert(
                Pathway(
                    storyId = storyId,
                    fromNodeId = bridgeNodeId,
                    toNodeId = groveNodeId,
                    exitId = plankExitId,
                    description = "You land on the far bank, heart hammering.",
                    ruleType = RuleType.NONE,
                ),
            )

            treasureDao.insert(
                Treasure(
                    storyId = storyId,
                    nodeId = groveNodeId,
                    name = "The Naimisha Ember",
                    description = "A clay cup holding one undying flame, warm as morning.",
                    itemType = ItemType.KEY_ITEM,
                    effectJson = """{"effect":"RELIGHT_LAMP","karma_bonus":2}""",
                ),
            )

            storyDao.updateSpineReady(storyId, shrineNodeId, GenStatus.READY)
        }
    }
}