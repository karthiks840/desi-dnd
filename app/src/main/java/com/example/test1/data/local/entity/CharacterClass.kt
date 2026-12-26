package com.example.test1.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.test1.model.StatType

/**
 * A reusable character class (blueprint layer). Table name stays `characters`
 * per schema; the class models Warrior / Healer / Spy / Scholar archetypes.
 */
@Entity(tableName = "characters")
data class CharacterClass(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "class_name") val className: String,
    val description: String = "",
    @ColumnInfo(name = "base_hp") val baseHp: Int,
    @ColumnInfo(name = "base_strength") val baseStrength: Int,
    @ColumnInfo(name = "base_wisdom") val baseWisdom: Int,
    @ColumnInfo(name = "base_charisma") val baseCharisma: Int,
    @ColumnInfo(name = "ability_name") val abilityName: String,
    @ColumnInfo(name = "ability_description") val abilityDescription: String = "",
    @ColumnInfo(name = "ability_stat") val abilityStat: StatType,
    @ColumnInfo(name = "ability_uses_per_session") val abilityUsesPerSession: Int = 1,
)