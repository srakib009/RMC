package com.example.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SipAccountDao {
    @Query("SELECT * FROM sip_accounts ORDER BY isActive DESC, createdAtMs DESC")
    fun observeAll(): Flow<List<SipAccountEntity>>

    @Query("SELECT * FROM sip_accounts WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveAccount(): SipAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SipAccountEntity): Long

    @Update
    suspend fun update(entity: SipAccountEntity)

    @Query("UPDATE sip_accounts SET isActive = 0")
    suspend fun deactivateAll()

    @Query("UPDATE sip_accounts SET isActive = 1 WHERE id = :accountId")
    suspend fun activateById(accountId: Long)

    @Transaction
    suspend fun setOnlyActive(accountId: Long) {
        deactivateAll()
        activateById(accountId)
    }

    @Query("DELETE FROM sip_accounts WHERE id = :accountId")
    suspend fun deleteById(accountId: Long)
}

@Dao
interface CallLogDao {
    @Query("SELECT * FROM call_logs ORDER BY timestampMs DESC LIMIT 200")
    fun observeAll(): Flow<List<CallLogEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(log: CallLogEntity): Long

    @Query("DELETE FROM call_logs WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM call_logs")
    suspend fun clearAll()
}

@Dao
interface SipContactDao {
    @Query("SELECT * FROM sip_contacts ORDER BY isFavorite DESC, displayName ASC")
    fun observeAll(): Flow<List<SipContactEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(contact: SipContactEntity): Long

    @Update
    suspend fun update(contact: SipContactEntity)

    @Query("DELETE FROM sip_contacts WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CallRecordingDao {
    @Query("SELECT * FROM call_recordings ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<CallRecordingEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(recording: CallRecordingEntity): Long

    @Query("DELETE FROM call_recordings WHERE id = :id")
    suspend fun deleteById(id: Long)
}
