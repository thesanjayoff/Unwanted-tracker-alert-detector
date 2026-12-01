package org.nizhal.app.ui

import org.nizhal.bleparsers.TrackerFamily
import org.nizhal.detection.AlertLevel

fun TrackerFamily.displayName(): String = when (this) {
    TrackerFamily.APPLE_FINDMY -> "Apple Find My accessory (e.g. AirTag)"
    TrackerFamily.GOOGLE_FINDHUB -> "Google Find Hub accessory"
    TrackerFamily.DULT_GENERIC -> "Generic unwanted-tracker-protocol accessory"
    TrackerFamily.SAMSUNG_SMARTTAG -> "Samsung SmartTag"
    TrackerFamily.TILE -> "Tile (experimental detection)"
}

fun AlertLevel.displayName(): String = when (this) {
    AlertLevel.NONE -> "No concern"
    AlertLevel.NOTE -> "Note"
    AlertLevel.WARNING -> "Warning"
    AlertLevel.URGENT -> "Urgent"
}

/** Short, human identity label from a linker key like
 * "apple_findmy:ab12cd34" -- shows the family plus a short suffix so two
 * different accessories of the same family are still distinguishable. */
fun identityShortLabel(identityKey: String): String {
    val family = identityKey.substringBefore(":")
    val suffix = identityKey.substringAfter(":", "").takeLast(6)
    val name = TrackerFamily.entries.find { it.id == family }?.displayName() ?: family
    return if (suffix.isNotEmpty()) "$name (#$suffix)" else name
}
