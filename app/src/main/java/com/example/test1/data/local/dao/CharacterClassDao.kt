package com.example.test1.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.example.test1.data.local.entity.CharacterClass
import kotlinx.coroutines.flow.Flow

@Dao
interface CharacterClassDao {

    @Query("SELECT * FROM characters ORDER BY id")
    fun observeAll(): Flow<List<CharacterClass>>

    @Query("SELECT * FROM characters ORDER BY id")
    suspend fun getAll(): List<CharacterClass>

    @Query("SELECT * FROM characters WHERE id = :classId")
    suspend fun getById(classId: Long): CharacterClass?

    @Query("SELECT * FROM characters WHERE class_name = :className LIMIT 1")
    suspend fun getByName(className: String): CharacterClass?

    @Query("SELECT COUNT(*) FROM characters")
    suspend fun countClasses(): Int

    @Insert
    suspend fun insert(characterClass: CharacterClass): Long

    @Insert
    suspend fun insertAll(characterClasses: List<CharacterClass>)
}