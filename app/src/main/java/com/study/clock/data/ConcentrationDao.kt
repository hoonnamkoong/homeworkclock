package com.study.clock.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ConcentrationDao {
    @Insert
    suspend fun insertRecord(record: ConcentrationRecord)

    @Query("SELECT * FROM concentration_records ORDER BY timestamp DESC")
    fun getAllRecords(): Flow<List<ConcentrationRecord>>

    @Query("SELECT * FROM concentration_records WHERE subject = :subject ORDER BY timestamp DESC")
    fun getRecordsBySubject(subject: String): Flow<List<ConcentrationRecord>>

    @Query("SELECT * FROM concentration_records WHERE timestamp BETWEEN :startDate AND :endDate ORDER BY timestamp DESC")
    fun getRecordsByDateRange(startDate: Long, endDate: Long): Flow<List<ConcentrationRecord>>

    @Query("DELETE FROM concentration_records WHERE timestamp < :cutoff")
    suspend fun deleteOlderThan(cutoff: Long)
}
