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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.nizhal.app.R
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
                title = { Text(stringResource(R.string.safety_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Text(stringResource(R.string.safety_back)) } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.safety_immediate_danger_title), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.error)
                    Text(
                        stringResource(R.string.safety_immediate_danger_body),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Button(onClick = { dial(context, "112") }) { Text(stringResource(R.string.safety_call_112)) }
                }
            }

            Text(
                stringResource(R.string.safety_before_disabling),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                stringResource(R.string.safety_not_for_people),
                style = MaterialTheme.typography.bodyMedium,
            )

            Divider()
            Text(stringResource(R.string.safety_india_resources_title), style = MaterialTheme.typography.titleMedium)
            for (resource in INDIA_HELPLINE_RESOURCES) {
                HelplineCard(resource.name, resource.contact, resource.description, resource.sourceUrl, resource.lastChecked, resource.status)
            }

            Divider()
            if (!showDisablingGuidance) {
                Text(
                    stringResource(R.string.safety_show_disabling_prompt),
                    style = MaterialTheme.typography.bodySmall,
                )
                Button(onClick = { showDisablingGuidance = true }) { Text(stringResource(R.string.safety_show_disabling_button)) }
            } else {
                Text(stringResource(R.string.safety_disabling_title), style = MaterialTheme.typography.titleMedium)
                Text(disablingGuidanceFor(context, familyId), style = MaterialTheme.typography.bodyMedium)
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
                VerificationStatus.OFFICIAL_VERIFIED -> stringResource(R.string.safety_status_official) to Color(0xFF2E7D32)
                VerificationStatus.NGO_SELF_REPORTED -> stringResource(R.string.safety_status_ngo) to Color(0xFFB8860B)
                VerificationStatus.UNVERIFIED_CONFLICTING -> stringResource(R.string.safety_status_unverified) to MaterialTheme.colorScheme.error
            }
            Text(stringResource(R.string.safety_checked_on, statusText, lastChecked), style = MaterialTheme.typography.labelSmall, color = statusColor)
            Text(sourceUrl, style = MaterialTheme.typography.labelSmall)
        }
    }
}

private fun dial(context: android.content.Context, number: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))) }
}

private fun disablingGuidanceFor(context: android.content.Context, familyId: String?): String {
    val family = TrackerFamily.entries.find { it.id == familyId }
    val resId = when (family) {
        TrackerFamily.APPLE_FINDMY -> R.string.safety_disabling_apple
        TrackerFamily.GOOGLE_FINDHUB -> R.string.safety_disabling_google
        TrackerFamily.SAMSUNG_SMARTTAG -> R.string.safety_disabling_samsung
        TrackerFamily.TILE -> R.string.safety_disabling_tile
        TrackerFamily.DULT_GENERIC, null -> R.string.safety_disabling_generic
    }
    return context.getString(resId)
}
