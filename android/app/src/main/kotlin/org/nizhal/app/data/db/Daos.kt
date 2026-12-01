package org.nizhal.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface IdentityDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(identity: IdentityEntity)

    @Query("UPDATE identities SET lastSeen = :lastSeen WHERE identityKey = :key")
    suspend fun touchLastSeen(key: String, lastSeen: Double)

    @Transaction
    suspend fun upsertSeen(key: String, family: String, timestamp: Double) {
        insertIfAbsent(IdentityEntity(identityKey = key, family = family, firstSeen = timestamp, lastSeen = timestamp))
        touchLastSeen(key, timestamp)
    }

    @Query("UPDATE identities SET isOwner = 1, isKnown = 1, knownLabel = :label, knownExpiry = NULL WHERE identityKey = :key")
    suspend fun registerOwner(key: String, label: String)

    @Query("UPDATE identities SET isKnown = 1, knownLabel = :label, knownExpiry = :expiry WHERE identityKey = :key")
    suspend fun registerKnown(key: String, label: String, expiry: Double?)

    @Query("UPDATE identities SET isKnown = 0, knownLabel = NULL WHERE knownExpiry IS NOT NULL AND knownExpiry < :now AND isOwner = 0")
    suspend fun expireKnownTrackers(now: Double): Int

    @Query("UPDATE identities SET flagged = :flagged, flaggedAt = :now WHERE identityKey = :key")
    suspend fun setFlagged(key: String, flagged: Boolean, now: Double?)

    @Query("SELECT isKnown OR isOwner FROM identities WHERE identityKey = :key")
    suspend fun isKnownOrOwner(key: String): Boolean?

    @Query("SELECT * FROM identities")
    fun observeAll(): Flow<List<IdentityEntity>>

    @Query("SELECT * FROM identities WHERE identityKey = :key")
    suspend fun get(key: String): IdentityEntity?

    @Query("SELECT DISTINCT identityKey FROM identities")
    suspend fun allIdentityKeys(): List<String>
}

@Dao
interface SightingDao {
    @Insert
    suspend fun insert(sighting: SightingEntity)

    @Query("SELECT * FROM sightings WHERE identityKey = :key ORDER BY timestamp ASC")
    suspend fun forIdentity(key: String): List<SightingEntity>

    @Query("SELECT * FROM sightings WHERE identityKey = :key ORDER BY timestamp ASC")
    fun observeForIdentity(key: String): Flow<List<SightingEntity>>

    @Query("DELETE FROM sightings WHERE timestamp < :cutoff AND identityKey NOT IN (SELECT identityKey FROM identities WHERE flagged = 1)")
    suspend fun purgeExpired(cutoff: Double): Int

    @Query("SELECT COUNT(*) FROM sightings WHERE identityKey = :key")
    suspend fun countForIdentity(key: String): Int

    @Query("SELECT * FROM sightings WHERE lat IS NOT NULL AND lon IS NOT NULL ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecentWithLocation(limit: Int = 200): Flow<List<SightingEntity>>
}

@Dao
interface ZoneDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(zone: ZoneEntity)

    @Query("SELECT * FROM zones")
    suspend fun all(): List<ZoneEntity>

    @Query("SELECT * FROM zones")
    fun observeAll(): Flow<List<ZoneEntity>>

    @Query("DELETE FROM zones WHERE name = :name")
    suspend fun delete(name: String)
}

@Dao
interface LinkEventDao {
    @Insert
    suspend fun insert(event: LinkEventEntity)

    @Query("SELECT * FROM link_events WHERE identityKey = :key ORDER BY timestamp ASC")
    suspend fun forIdentity(key: String): List<LinkEventEntity>
}

@Dao
interface AlertDao {
    @Insert
    suspend fun insert(alert: AlertEntity): Long

    @Query("SELECT * FROM alerts ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AlertEntity>>

    @Query("SELECT * FROM alerts WHERE identityKey = :key ORDER BY createdAt DESC")
    suspend fun forIdentity(key: String): List<AlertEntity>

    @Query("SELECT * FROM alerts WHERE id = :id")
    suspend fun getById(id: Long): AlertEntity?

    @Update
    suspend fun update(alert: AlertEntity)

    @Query("UPDATE alerts SET acknowledged = 1 WHERE id = :id")
    suspend fun acknowledge(id: Long)

    @Query("UPDATE alerts SET resolution = :resolution, acknowledged = 1 WHERE id = :id")
    suspend fun resolve(id: Long, resolution: String)
}

@Dao
interface EvidenceNoteDao {
    @Insert
    suspend fun insert(note: EvidenceNoteEntity)

    @Query("SELECT * FROM evidence_notes WHERE identityKey = :key ORDER BY timestamp ASC")
    suspend fun forIdentity(key: String): List<EvidenceNoteEntity>
}
