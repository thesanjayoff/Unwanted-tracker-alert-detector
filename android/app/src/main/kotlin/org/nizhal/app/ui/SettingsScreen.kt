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
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.nizhal.app.BuildConfig
import org.nizhal.app.NizhalApplication
import org.nizhal.app.R
import org.nizhal.app.demo.DemoDataSeeder
import org.nizhal.detection.PRESETS

@Composable
private fun sensitivityLabel(key: String): String = when (key) {
    "conservative" -> stringResource(R.string.settings_sensitivity_conservative)
    "balanced" -> stringResource(R.string.settings_sensitivity_balanced)
    "sensitive" -> stringResource(R.string.settings_sensitivity_sensitive)
    else -> key
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    var sensitivity by remember { mutableStateOf(app.settings.sensitivity) }
    var retentionDays by remember { mutableStateOf(app.settings.retentionDays.toFloat()) }
    var discreet by remember { mutableStateOf(app.settings.discreetModeEnabled) }
    var appLockEnabled by remember { mutableStateOf(app.settings.appLockEnabled) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val demoDataLoadedMessage = stringResource(R.string.settings_demo_data_loaded)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Text(stringResource(R.string.settings_back)) } },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) { Snackbar(it) } },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.settings_sensitivity_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.settings_sensitivity_body),
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (preset in PRESETS.keys) {
                    val selected = preset == sensitivity
                    if (selected) {
                        Button(onClick = {}) { Text(sensitivityLabel(preset)) }
                    } else {
                        OutlinedButton(onClick = { sensitivity = preset; app.settings.sensitivity = preset }) { Text(sensitivityLabel(preset)) }
                    }
                }
            }

            Divider()
            Text(stringResource(R.string.settings_retention_title, retentionDays.toString()), style = MaterialTheme.typography.titleMedium)
            Slider(
                value = retentionDays,
                onValueChange = { retentionDays = it; app.settings.retentionDays = it.toInt() },
                valueRange = 1f..30f,
                steps = 28,
            )
            Text(
                stringResource(R.string.settings_retention_body),
                style = MaterialTheme.typography.bodySmall,
            )

            Divider()
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.fillMaxWidth(0.8f)) {
                    Text(stringResource(R.string.settings_discreet_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.settings_discreet_body),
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
                    Text(stringResource(R.string.settings_app_lock_title), style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(R.string.settings_app_lock_body, BuildConfig.APP_NAME),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Switch(
                    checked = appLockEnabled,
                    onCheckedChange = { appLockEnabled = it; app.settings.appLockEnabled = it },
                )
            }

            Divider()
            Text(stringResource(R.string.settings_battery_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.settings_battery_body, BuildConfig.APP_NAME),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = { openBatterySettings(context) }) { Text(stringResource(R.string.settings_battery_button)) }

            Divider()
            Text(stringResource(R.string.settings_demo_data_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.settings_demo_data_body, BuildConfig.APP_NAME),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = {
                scope.launch {
                    DemoDataSeeder.seed(app.repository)
                    snackbarHostState.showSnackbar(demoDataLoadedMessage)
                }
            }) { Text(stringResource(R.string.settings_demo_data_button)) }

            Divider()
            Text(stringResource(R.string.settings_danger_zone_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
            Button(onClick = { showWipeConfirm = true }) { Text(stringResource(R.string.settings_clear_everything)) }
        }
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text(stringResource(R.string.settings_wipe_confirm_title)) },
            text = { Text(stringResource(R.string.settings_wipe_confirm_body)) },
            confirmButton = {
                Button(onClick = {
                    app.repository.wipeEverything()
                    showWipeConfirm = false
                }) { Text(stringResource(R.string.settings_wipe_confirm_delete)) }
            },
            dismissButton = { OutlinedButton(onClick = { showWipeConfirm = false }) { Text(stringResource(R.string.settings_wipe_confirm_cancel)) } },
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
