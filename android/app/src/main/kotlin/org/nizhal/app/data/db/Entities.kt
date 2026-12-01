package org.nizhal.app.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room schema -- a straight port of scanner/nizhal_scanner/storage.py's
 * SQLite schema, so the same privacy/retention model applies on Android:
 * everything local, sightings auto-delete after a configurable window
 * unless the tracker is flagged, and the whole database is encrypted
 * (see NizhalDatabase.kt) with a key held in the Android Keystore.
 */
@Entity(tableName = "identities")
data class IdentityEntity(
    @PrimaryKey val identityKey: String,
    val family: String,
    val firstSeen: Double,
    val lastSeen: Double,
    val isOwner: Boolean = false,
    val isKnown: Boolean = false,
    val knownLabel: String? = null,
    val knownExpiry: Double? = null,
    val flagged: Boolean = false,
    val flaggedAt: Double? = null,
)

@Entity(
    tableName = "sightings",
    foreignKeys = [
        ForeignKey(
            entity = IdentityEntity::class,
            parentColumns = ["identityKey"],
            childColumns = ["identityKey"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("identityKey"), Index("timestamp")],
)
data class SightingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityKey: String,
    val family: String,
    val state: String?,
    val confidence: String?,
    val timestamp: Double,
    val lat: Double?,
    val lon: Double?,
    val accuracyM: Double?,
    val locationSource: String?,
    val rssi: Int?,
    val motionState: String?,
    val batteryLevel: String?,
)

@Entity(tableName = "zones")
data class ZoneEntity(
    @PrimaryKey val name: String,
    val lat: Double,
    val lon: Double,
    val radiusM: Double,
)

@Entity(tableName = "link_events", indices = [Index("identityKey")])
data class LinkEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityKey: String,
    val fromFingerprint: String,
    val toFingerprint: String,
    val confidence: String,
    val reason: String?,
    val timestamp: Double,
)

@Entity(tableName = "alerts", indices = [Index("identityKey")])
data class AlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityKey: String,
    val level: String,
    val category: String?,
    val confidence: Double,
    val createdAt: Double,
    val explanationJson: String,
    val acknowledged: Boolean = false,
    val resolution: String? = null, // "mine" | "found" | null
)

/** Evidence attached to a flagged tracker: a photo taken in place and/or
 * a free-text note, for the exported PDF timeline (see export/). */
@Entity(
    tableName = "evidence_notes",
    foreignKeys = [
        ForeignKey(
            entity = IdentityEntity::class,
            parentColumns = ["identityKey"],
            childColumns = ["identityKey"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("identityKey")],
)
data class EvidenceNoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val identityKey: String,
    val timestamp: Double,
    val note: String? = null,
    val photoPath: String? = null, // relative path under app-private storage, never a content:// shared uri
)
