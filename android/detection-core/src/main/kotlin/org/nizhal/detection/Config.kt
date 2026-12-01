package org.nizhal.detection

/** Shared defaults, mirrored from the Python scanner's config.py so both
 * implementations agree on the product's privacy/safety defaults. */
object DetectionConfig {
    /** Sightings auto-delete after this many days unless the tracker is flagged. */
    const val DEFAULT_RETENTION_DAYS = 7

    const val DEFAULT_SENSITIVITY = "balanced" // conservative | balanced | sensitive

    // Hostile-input / resource-abuse defenses.
    const val MAX_TRACKED_IDENTIFIERS = 500
    const val MAX_NEW_IDENTIFIERS_PER_MINUTE = 60
}
