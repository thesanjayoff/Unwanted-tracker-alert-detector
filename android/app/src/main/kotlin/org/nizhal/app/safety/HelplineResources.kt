package org.nizhal.app.safety

/**
 * India-specific help resources for the safety guide.
 *
 * Product rule: only list resources that were actually checked against a
 * named source, with a last-checked date, and flag anything the research
 * could not independently confirm rather than silently presenting it as
 * equally reliable. These were checked by web search on 2026-12-01;
 * phone numbers and services can change, so the in-app safety guide
 * should tell the user to verify a number before relying on it in a
 * crisis, and this list should be re-checked periodically rather than
 * trusted indefinitely.
 */
enum class VerificationStatus {
    /** Confirmed against an official government (PIB/ministry/NCW) source. */
    OFFICIAL_VERIFIED,
    /** The organization's own page states this, but it wasn't cross-checked against an independent second source. */
    NGO_SELF_REPORTED,
    /** Search turned up conflicting or only secondary-source claims; treat as a lead, not a confirmed fact. */
    UNVERIFIED_CONFLICTING,
}

data class HelplineResource(
    val name: String,
    val contact: String,
    val description: String,
    val sourceUrl: String,
    val lastChecked: String,
    val status: VerificationStatus,
)

val INDIA_HELPLINE_RESOURCES: List<HelplineResource> = listOf(
    HelplineResource(
        name = "Emergency Response Support System",
        contact = "112",
        description = "All-India single emergency number for police/fire/medical emergencies, including immediate danger.",
        sourceUrl = "https://www.mea.gov.in/helplineforwomenindistress",
        lastChecked = "2026-12-01",
        status = VerificationStatus.OFFICIAL_VERIFIED,
    ),
    HelplineResource(
        name = "National Commission for Women -- 24x7 Helpline",
        contact = "14490 (short code) or 7827170170",
        description = "Government helpline for women facing violence, harassment, or distress of any kind. Short code 14490 launched July 2026, linked to the existing 7827170170 line (active since July 2021).",
        sourceUrl = "https://www.ncw.gov.in/ncw-cells/ncw-women-helpline/",
        lastChecked = "2026-12-01",
        status = VerificationStatus.OFFICIAL_VERIFIED,
    ),
    HelplineResource(
        name = "Women Helpline 181",
        contact = "181",
        description = "24x7 toll-free emergency response, counselling, and referral service for women, run under the Ministry of Women & Child Development's Sambal/Mission Shakti scheme. In Delhi specifically, control of this line changed hands in mid-2024 -- confirm it is answering in your state before relying on it.",
        sourceUrl = "https://www.myscheme.gov.in/schemes/whl-181",
        lastChecked = "2026-12-01",
        status = VerificationStatus.OFFICIAL_VERIFIED,
    ),
    HelplineResource(
        name = "National Cyber Crime Helpline",
        contact = "1930, or report at cybercrime.gov.in",
        description = "Ministry of Home Affairs / I4C helpline for reporting cybercrime, including online stalking, harassment, and location-tracking abuse facilitated through apps or devices.",
        sourceUrl = "https://cybercrime.gov.in",
        lastChecked = "2026-12-01",
        status = VerificationStatus.OFFICIAL_VERIFIED,
    ),
    HelplineResource(
        name = "Snehalaya Snehadhar -- Stalking-specific helpline",
        contact = "9011363600",
        description = "An NGO-run helpline specifically for stalking: listens to concerns, helps assess risk, and advises on safety options. Not a government service -- this number comes from the organization's own site and was not independently cross-checked against a second source.",
        sourceUrl = "https://www.snehalaya.org/stalkingworkshop",
        lastChecked = "2026-12-01",
        status = VerificationStatus.NGO_SELF_REPORTED,
    ),
    HelplineResource(
        name = "Shakti Shalini Survivor Support Helpline",
        contact = "See shaktishalini.org for the current number",
        description = "Delhi-based NGO providing PAN-India 24x7 support for survivors of gender-based violence: crisis intervention, legal counselling, and follow-up support. Number intentionally omitted here since this app could not confirm it directly -- check the source before relying on it.",
        sourceUrl = "https://shaktishalini.org/?p=9398",
        lastChecked = "2026-12-01",
        status = VerificationStatus.NGO_SELF_REPORTED,
    ),
    HelplineResource(
        name = "Police Women Helpline (older number)",
        contact = "1091 / 1090",
        description = "Long-standing police women's helpline. Search results were inconsistent about whether this is still staffed everywhere now that 181 exists in most states -- treat it as a lead, and prefer 112 or 181 if 1091 doesn't connect.",
        sourceUrl = "https://dot.gov.in/sites/default/files/DOC070613-014.pdf",
        lastChecked = "2026-12-01",
        status = VerificationStatus.UNVERIFIED_CONFLICTING,
    ),
)
