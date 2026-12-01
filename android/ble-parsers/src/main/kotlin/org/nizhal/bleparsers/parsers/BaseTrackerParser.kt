package org.nizhal.bleparsers.parsers

import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import org.nizhal.bleparsers.TrackerFamily

/**
 * Pluggable parser interface for one tracker family.
 *
 * Every parser must treat [RawAdvertisement] as hostile input: it may be
 * truncated, padded, or deliberately malformed to try to crash or confuse
 * the app, or to spoof a tracker identity. A parser must never throw on
 * malformed input; [matches]/[parse] are called inside a bounded try/catch
 * by the registry, but parsers should still fail closed (return
 * false/null) rather than relying on that outer guard.
 */
interface BaseTrackerParser {
    val family: TrackerFamily

    /** Cheap, side-effect-free check: could this advert be our family? */
    fun matches(adv: RawAdvertisement): Boolean

    /**
     * Full parse. Only called after [matches] returns true. Must return
     * null (never throw) for malformed/ambiguous input.
     */
    fun parse(adv: RawAdvertisement): ParsedAdvertisement?
}
