package org.nizhal.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.nizhal.app.NizhalApplication
import org.nizhal.app.data.db.AlertEntity
import org.nizhal.app.data.decodeJsonArrayAsStringList

@Composable
fun AlertDetailScreen(
    alertId: Long,
    onBack: () -> Unit,
    onStartSweep: (target: String, family: String) -> Unit,
    onOpenSafetyGuide: (family: String?) -> Unit,
    onOpenEvidence: (identityKey: String) -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    val scope = rememberCoroutineScope()
    var alert by remember { mutableStateOf<AlertEntity?>(null) }

    LaunchedEffect(alertId) { alert = app.repository.getAlert(alertId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Alert details") },
                navigationIcon = { IconButton(onClick = onBack) { Text("<") } },
            )
        },
    ) { padding ->
        val current = alert
        if (current == null) {
            Text("Loading...", modifier = Modifier.padding(padding).padding(16.dp))
            return@Scaffold
        }
        val family = current.identityKey.substringBefore(":")

        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(identityShortLabel(current.identityKey), style = MaterialTheme.typography.headlineSmall)
            Text(
                "Confidence: ${(current.confidence * 100).toInt()}% -- this is a judgement, not certainty.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Divider()
            Text("Why this alert", style = MaterialTheme.typography.titleMedium)
            for (line in decodeJsonArrayAsStringList(current.explanationJson)) {
                Text("• $line", style = MaterialTheme.typography.bodyMedium)
            }

            Divider()
            Button(modifier = Modifier.fillMaxWidth(), onClick = { onStartSweep(current.identityKey, family) }) {
                Text("Find it: guided sweep")
            }
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { onOpenSafetyGuide(family) }) {
                Text("Safety guide for this tracker type")
            }
            OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { onOpenEvidence(current.identityKey) }) {
                Text("Evidence & export")
            }

            Divider()
            Text("Is this tracker actually yours or someone you know?", style = MaterialTheme.typography.titleMedium)
            Row2Buttons(
                leftLabel = "It's mine",
                onLeft = {
                    scope.launch {
                        app.repository.registerOwner(current.identityKey, "My accessory")
                        app.repository.resolveAlert(current.id, "mine")
                        alert = app.repository.getAlert(alertId)
                    }
                },
                rightLabel = "I found it / resolved",
                onRight = {
                    scope.launch {
                        app.repository.resolveAlert(current.id, "found")
                        alert = app.repository.getAlert(alertId)
                    }
                },
            )
            current.resolution?.let {
                Text("Marked as: $it", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun Row2Buttons(leftLabel: String, onLeft: () -> Unit, rightLabel: String, onRight: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        OutlinedButton(onClick = onLeft, modifier = Modifier.fillMaxWidth(0.5f)) { Text(leftLabel) }
        Button(onClick = onRight, modifier = Modifier.fillMaxWidth()) { Text(rightLabel) }
    }
}
