package org.nizhal.app.data

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.nizhal.app.data.db.AlertEntity
import org.nizhal.app.data.db.EvidenceNoteEntity
import org.nizhal.app.data.db.IdentityEntity
import org.nizhal.app.data.db.NizhalDatabase
import org.nizhal.app.data.db.SightingEntity
import org.nizhal.app.data.db.ZoneEntity
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.parsers.ParserRegistry
import org.nizhal.detection.FollowAssessment
import org.nizhal.detection.IdentityLinker
import org.nizhal.detection.Location
import org.nizhal.detection.PRESETS
import org.nizhal.detection.Sighting
import org.nizhal.detection.Zone
import org.nizhal.detection.annotateTransitContext
import org.nizhal.detection.assess

/**
 * Wires together parsing -> identity linking -> encrypted storage -> the
 * follow-detection scorer, the same pipeline shape as the Python
 * scanner's engine.py, adapted to Room/coroutines.
 *
 * One [IdentityLinker] instance is held for the app process's lifetime
 * (it is in-memory rotation-linking state, not persisted) -- see
 * [org.nizhal.app.NizhalApplication].
 */
class TrackerRepository(
    private val context: Context,
    private val linker: IdentityLinker,
) {
    private val db get() = NizhalDatabase.getInstance(context)

    suspend fun ingest(raw: RawAdvertisement, location: Location?, motionState: String): String? {
        val parsed = ParserRegistry.parse(raw) ?: return null
        val (identityKey, _) = linker.ingest(parsed, raw.timestamp, location)

        db.identityDao().upsertSeen(identityKey, parsed.family.id, raw.timestamp)
        db.sightingDao().insert(
            SightingEntity(
                identityKey = identityKey,
                family = parsed.family.id,
                state = parsed.state.id,
                confidence = parsed.confidence.id,
                timestamp = raw.timestamp,
                lat = location?.lat,
                lon = location?.lon,
                accuracyM = location?.accuracyM,
                locationSource = location?.source,
                rssi = raw.rssi,
                motionState = motionState,
                batteryLevel = parsed.batteryLevel,
            ),
        )
        return identityKey
    }

    suspend fun assessAll(sensitivity: String): List<FollowAssessment> {
        val zones = db.zoneDao().all().map { Zone(it.name, Location(it.lat, it.lon), it.radiusM) }
        val keys = db.identityDao().allIdentityKeys()
        val streams = mutableMapOf<String, List<Sighting>>()
        for (key in keys) {
            if (db.identityDao().isKnownOrOwner(key) == true) continue
            val rows = db.sightingDao().forIdentity(key)
            if (rows.isEmpty()) continue
            streams[key] = rows.map { it.toSighting() }
        }

        val thresholds = PRESETS.getValue(sensitivity)
        val filtered = annotateTransitContext(streams, thresholds.transitWindowS, thresholds.transitMinFellowTrackers)

        val results = mutableListOf<FollowAssessment>()
        for ((key, sightings) in filtered) {
            val result = assess(key, sightings, zones, sensitivity)
            results.add(result)
            if (result.alertLevel.id != "none") {
                db.alertDao().insert(
                    AlertEntity(
                        identityKey = key,
                        level = result.alertLevel.id,
                        category = result.category?.id,
                        confidence = result.confidence,
                        createdAt = System.currentTimeMillis() / 1000.0,
                        explanationJson = encodeStringListAsJsonArray(result.explanation),
                    ),
                )
            }
        }
        return results
    }

    private fun SightingEntity.toSighting(): Sighting = Sighting(
        identityKey = identityKey,
        family = org.nizhal.bleparsers.TrackerFamily.entries.first { it.id == family },
        timestamp = timestamp,
        location = if (lat != null && lon != null) {
            Location(lat, lon, accuracyM ?: 50.0, locationSource ?: "unknown")
        } else {
            null
        },
        rssi = rssi ?: -90,
        motionState = motionState ?: "unknown",
        isKnown = false, // already filtered out above; kept false here since it's not re-checked per-row
    )

    /**
     * Inserts a sighting directly, bypassing BLE parsing, for an
     * identity key the caller already knows -- used only by
     * [org.nizhal.app.demo.DemoDataSeeder] so the UI has something to
     * show on first run without real tracker hardware. Real sightings
     * always go through [ingest] instead.
     */
    suspend fun seedSighting(
        identityKey: String,
        family: String,
        timestamp: Double,
        location: Location?,
        rssi: Int,
        motionState: String,
    ) {
        db.identityDao().upsertSeen(identityKey, family, timestamp)
        db.sightingDao().insert(
            SightingEntity(
                identityKey = identityKey,
                family = family,
                state = "separated",
                confidence = "confirmed",
                timestamp = timestamp,
                lat = location?.lat,
                lon = location?.lon,
                accuracyM = location?.accuracyM,
                locationSource = location?.source,
                rssi = rssi,
                motionState = motionState,
                batteryLevel = "unknown",
            ),
        )
    }

    suspend fun registerOwner(identityKey: String, label: String) = db.identityDao().registerOwner(identityKey, label)

    suspend fun registerKnown(identityKey: String, label: String, expiryEpochSeconds: Double?) =
        db.identityDao().registerKnown(identityKey, label, expiryEpochSeconds)

    suspend fun expireKnownTrackers(nowEpochSeconds: Double): Int = db.identityDao().expireKnownTrackers(nowEpochSeconds)

    suspend fun setFlagged(identityKey: String, flagged: Boolean, nowEpochSeconds: Double?) =
        db.identityDao().setFlagged(identityKey, flagged, nowEpochSeconds)

    suspend fun purgeExpiredSightings(retentionDays: Double, nowEpochSeconds: Double): Int =
        db.sightingDao().purgeExpired(nowEpochSeconds - retentionDays * 86400)

    suspend fun upsertZone(zone: ZoneEntity) = db.zoneDao().upsert(zone)
    suspend fun deleteZone(name: String) = db.zoneDao().delete(name)
    suspend fun zones(): List<ZoneEntity> = db.zoneDao().all()
    fun observeZones(): Flow<List<ZoneEntity>> = db.zoneDao().observeAll()

    fun observeAlerts(): Flow<List<AlertEntity>> = db.alertDao().observeAll()
    fun observeRecentSightingsWithLocation(): Flow<List<SightingEntity>> = db.sightingDao().observeRecentWithLocation()
    suspend fun alertsFor(identityKey: String) = db.alertDao().forIdentity(identityKey)
    suspend fun getAlert(id: Long): AlertEntity? = db.alertDao().getById(id)
    fun observeIdentities(): Flow<List<IdentityEntity>> = db.identityDao().observeAll()
    suspend fun identity(key: String): IdentityEntity? = db.identityDao().get(key)
    suspend fun sightingsFor(key: String): List<SightingEntity> = db.sightingDao().forIdentity(key)

    suspend fun acknowledgeAlert(id: Long) = db.alertDao().acknowledge(id)
    suspend fun resolveAlert(id: Long, resolution: String) = db.alertDao().resolve(id, resolution)

    suspend fun addEvidenceNote(identityKey: String, timestamp: Double, note: String?, photoPath: String?) =
        db.evidenceNoteDao().insert(EvidenceNoteEntity(identityKey = identityKey, timestamp = timestamp, note = note, photoPath = photoPath))

    suspend fun evidenceFor(identityKey: String) = db.evidenceNoteDao().forIdentity(identityKey)

    /** "Clear everything now": wipes the encrypted database file and all
     * in-memory linking state. */
    fun wipeEverything() {
        linker.reset()
        NizhalDatabase.wipeAndReset(context)
    }
}

/**
 * The alert explanation is a small list of plain-English strings (see
 * FollowAssessment.explanation); encoding/decoding it as JSON ourselves
 * avoids pulling in a general-purpose JSON library for one tiny use.
 * Each string is escaped minimally (quotes/backslashes/control chars),
 * which is all plain English explanation text ever needs.
 */
fun encodeStringListAsJsonArray(items: List<String>): String =
    items.joinToString(prefix = "[", postfix = "]", separator = ",") { s ->
        val escaped = buildString {
            for (c in s) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    else -> append(c)
                }
            }
        }
        "\"$escaped\""
    }

fun decodeJsonArrayAsStringList(json: String): List<String> {
    val trimmed = json.trim()
    if (trimmed.length < 2 || trimmed.first() != '[' || trimmed.last() != ']') return emptyList()
    val inner = trimmed.substring(1, trimmed.length - 1)
    if (inner.isBlank()) return emptyList()

    val result = mutableListOf<String>()
    val current = StringBuilder()
    var inString = false
    var escaping = false
    for (c in inner) {
        when {
            escaping -> {
                current.append(
                    when (c) {
                        'n' -> '\n'
                        '"' -> '"'
                        '\\' -> '\\'
                        else -> c
                    }
                )
                escaping = false
            }
            c == '\\' && inString -> escaping = true
            c == '"' -> inString = !inString
            c == ',' && !inString -> {
                result.add(current.toString())
                current.clear()
            }
            else -> current.append(c)
        }
    }
    if (current.isNotEmpty()) result.add(current.toString())
    return result
}
