package org.nizhal.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Divider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.nizhal.app.NizhalApplication
import org.nizhal.detection.PRESETS

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    var sensitivity by remember { mutableStateOf(app.settings.sensitivity) }
    var retentionDays by remember { mutableStateOf(app.settings.retentionDays.toFloat()) }
    var discreet by remember { mutableStateOf(app.settings.discreetModeEnabled) }
    var appLockEnabled by remember { mutableStateOf(app.settings.appLockEnabled) }
    var showWipeConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = { IconButton(onClick = onBack) { Text("<") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Alert sensitivity", style = MaterialTheme.typography.titleMedium)
            Text(
                "Sensitive raises alerts sooner but with more false alarms. Conservative waits for stronger evidence.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in PRESETS.keys) {
                    val selected = preset == sensitivity
                    if (selected) {
                        Button(onClick = {}) { Text(preset) }
                    } else {
                        OutlinedButton(onClick = { sensitivity = preset; app.settings.sensitivity = preset }) { Text(preset) }
                    }
                }
            }

            Divider()
            Text("Keep sightings for $retentionDays days", style = MaterialTheme.typography.titleMedium)
            Slider(
                value = retentionDays,
                onValueChange = { retentionDays = it; app.settings.retentionDays = it.toInt() },
                valueRange = 1f..30f,
                steps = 28,
            )
            Text(
                "Sightings older than this are deleted automatically, unless you've flagged that tracker as evidence.",
                style = MaterialTheme.typography.bodySmall,
            )

            Divider()
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth(0.8f)) {
                    Text("Discreet mode", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Shows a neutral app name/icon and hides alert content on the lock screen. Useful if someone else might see your phone.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = discreet,
                    onCheckedChange = {
                        discreet = it
                        app.settings.discreetModeEnabled = it
                        DiscreetModeManager.apply(context, app.settings)
                    },
                )
            }

            Divider()
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth(0.8f)) {
                    Text("Require unlock to open app", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Uses your device's existing screen lock (fingerprint/face/PIN) -- Nizhal never reads or stores biometric data itself.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = appLockEnabled,
                    onCheckedChange = { appLockEnabled = it; app.settings.appLockEnabled = it },
                )
            }

            Divider()
            Text("Battery optimization", style = MaterialTheme.typography.titleMedium)
            Text(
                "Some phone brands aggressively stop background apps. If scanning seems to stop unexpectedly, allow Nizhal to run unrestricted in your battery settings.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { openBatterySettings(context) }) { Text("Open battery settings") }

            Divider()
            Text("Danger zone", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            Button(onClick = { showWipeConfirm = true }) { Text("Clear everything now") }
        }
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text("Clear everything now?") },
            text = { Text("This permanently deletes all sightings, alerts, and evidence notes on this device. This cannot be undone.") },
            confirmButton = {
                Button(onClick = {
                    app.repository.wipeEverything()
                    showWipeConfirm = false
                }) { Text("Delete everything") }
            },
            dismissButton = { OutlinedButton(onClick = { showWipeConfirm = false }) { Text("Cancel") } },
        )
    }
}

private fun openBatterySettings(context: android.content.Context) {
    val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    } else {
        Intent(Settings.ACTION_SETTINGS)
    }
    runCatching { context.startActivity(intent) }
}
