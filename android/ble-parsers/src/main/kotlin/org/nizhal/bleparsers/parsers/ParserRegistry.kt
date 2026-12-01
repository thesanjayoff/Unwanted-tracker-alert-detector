package org.nizhal.bleparsers.parsers

import org.nizhal.bleparsers.BleParserConfig
import org.nizhal.bleparsers.ParsedAdvertisement
import org.nizhal.bleparsers.RawAdvertisement
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Parser registry: tries each known family's parser against a raw
 * advertisement, in priority order, and returns the first match.
 *
 * Safety rule (hostile-input defense): a parser is never trusted to be
 * exception-safe on its own. Every call into a parser is wrapped here so
 * a malformed or deliberately hostile advertisement can, at worst, fail
 * to be recognized as a tracker -- it can never crash or hang the
 * scanner.
 */
object ParserRegistry {
    private val log = Logger.getLogger(ParserRegistry::class.qualifiedName)

    // Cosmetic-only brand overlay: these brands ship current-generation
    // hardware that rides on the Apple/Google protocols rather than
    // having a protocol of their own, so a local-name match should just
    // relabel the already-identified family, not create a separate one.
    private val BRAND_NAME_HINTS = listOf("chipolo", "pebblebee")

    private val parsers: List<BaseTrackerParser> = listOf(
        AppleFindMyParser(),
        GoogleFindHubParser(),
        DultGenericParser(),
        SamsungSmartTagParser(),
        TileParser(),
    )

    private fun brandHint(adv: RawAdvertisement): String? {
        val name = adv.localName?.lowercase() ?: return null
        return BRAND_NAME_HINTS.firstOrNull { name.contains(it) }
    }

    /** Returns a ParsedAdvertisement if [adv] matches a known tracker
     * family, else null. Never throws. */
    fun parse(adv: RawAdvertisement): ParsedAdvertisement? {
        if (adv.totalBytes() > BleParserConfig.MAX_RAW_ADVERTISEMENT_BYTES) {
            log.warning("rejecting oversized advertisement (${adv.totalBytes()} bytes)")
            return null
        }

        for (parser in parsers) {
            val result = try {
                if (!parser.matches(adv)) continue
                parser.parse(adv)
            } catch (e: Exception) {
                // BLE input is hostile by design; never let a parser bug
                // propagate out of the registry.
                log.log(Level.WARNING, "parser ${parser.family} threw on advertisement; treating as no match", e)
                continue
            }
            if (result == null) continue

            val brand = brandHint(adv)
            return if (brand != null && result.brandHint == null) {
                result.copy(brandHint = brand)
            } else {
                result
            }
        }
        return null
    }
}
