package org.nizhal.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.nizhal.app.safety.INDIA_HELPLINE_RESOURCES
import org.nizhal.app.safety.VerificationStatus
import org.nizhal.bleparsers.TrackerFamily

@Composable
fun SafetyGuideScreen(familyId: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    var showDisablingGuidance by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Safety guide") },
                navigationIcon = { IconButton(onClick = onBack) { Text("<") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("If you are in immediate danger", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error)
                    Text(
                        "Call 112 right now. Your physical safety comes before investigating a tracker, finding proof, or anything else in this app.",
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Button(onClick = { dial(context, "112") }) { Text("Call 112") }
                }
            }

            Text(
                "Before touching or disabling a suspected tracker: consider documenting it first (photos in place, notes, the Evidence screen's export) and contacting support or police. Disabling or removing a tracker may alert whoever placed it that it has been found.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "This app cannot identify or help you locate a PERSON -- only accessories broadcasting Bluetooth signals. If you believe a specific person is stalking you, that is a matter for support services and, where safe, law enforcement.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Divider()
            Text("India help resources", style = MaterialTheme.typography.titleMedium)
            for (resource in INDIA_HELPLINE_RESOURCES) {
                HelplineCard(resource.name, resource.contact, resource.description, resource.sourceUrl, resource.lastChecked, resource.status)
            }

            Divider()
            if (!showDisablingGuidance) {
                Text(
                    "Guidance on disabling a specific tracker type is available below, but please read everything above first.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { showDisablingGuidance = true }) { Text("I've read the above -- show disabling guidance") }
            } else {
                Text("Disabling guidance", style = MaterialTheme.typography.titleMedium)
                Text(disablingGuidanceFor(familyId), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun HelplineCard(name: String, contact: String, description: String, sourceUrl: String, lastChecked: String, status: VerificationStatus) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(contact, style = MaterialTheme.typography.bodyLarge)
            Text(description, style = MaterialTheme.typography.bodySmall)
            val (statusText, statusColor) = when (status) {
                VerificationStatus.OFFICIAL_VERIFIED -> "Verified against an official government source" to Color(0xFF2E7D32)
                VerificationStatus.NGO_SELF_REPORTED -> "From the organization's own page, not independently cross-checked" to Color(0xFFB8860B)
                VerificationStatus.UNVERIFIED_CONFLICTING -> "Unverified / conflicting sources -- treat as a lead, confirm before relying on it" to MaterialTheme.colorScheme.error
            }
            Text("$statusText -- checked $lastChecked", style = MaterialTheme.typography.labelSmall, color = statusColor)
            Text(sourceUrl, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun dial(context: android.content.Context, number: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))) }
}

private fun disablingGuidanceFor(familyId: String?): String {
    val family = TrackerFamily.entries.find { it.id == familyId }
    return when (family) {
        TrackerFamily.APPLE_FINDMY ->
            "Apple accessories (e.g. AirTags) usually have a removable battery compartment -- twist/pry the back open per the manufacturer's instructions and remove the battery. This stops it broadcasting and stops it being usable to locate anything further, but it also tells whoever placed it that it has been found (if they check the Find My app)."
        TrackerFamily.GOOGLE_FINDHUB ->
            "Most Google Find Hub Network accessories have a removable battery or a dedicated disable button -- check the specific manufacturer's documentation for your accessory's model, since this varies by brand."
        TrackerFamily.SAMSUNG_SMARTTAG ->
            "Samsung SmartTags typically have a removable coin-cell battery compartment on the back. Removing the battery stops it broadcasting."
        TrackerFamily.TILE ->
            "Tile trackers typically have a removable battery compartment. Note Tile detection in this app is experimental and less certain than other families."
        TrackerFamily.DULT_GENERIC, null ->
            "This accessory was recognized only by a generic, cross-manufacturer signal, so this app doesn't know its specific disable procedure. Look for a battery compartment, or check if you can identify the manufacturer from the physical accessory and consult their documentation."
    }
}
