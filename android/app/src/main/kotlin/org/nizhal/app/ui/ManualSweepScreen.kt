package org.nizhal.app.ui

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.nizhal.app.NizhalApplication
import org.nizhal.app.data.ManualSweepController
import org.nizhal.app.data.rssiToProximityFraction
import org.nizhal.app.data.smoothedRssiToProximityLabel
import org.nizhal.app.permissions.PermissionsHelper
import org.nizhal.bleparsers.TrackerFamily

private const val SWEEP_DURATION_S = 120

@Composable
fun ManualSweepScreen(targetIdentityKey: String?, familyId: String?, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    val scope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) {
        if (!PermissionsHelper.canScanAtAll(context)) {
            permissionLauncher.launch(bleRuntimePermissions())
        }
    }

    val controller = remember { ManualSweepController(context, app.linkerForManualSweep(), app.repository) }
    var secondsLeft by remember { mutableStateOf(SWEEP_DURATION_S) }
    var previousRssi by remember { mutableStateOf<Double?>(null) }
    var playSoundResult by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        controller.targetIdentityKey = targetIdentityKey
        if (PermissionsHelper.canScanAtAll(context)) controller.start()
        onDispose { controller.stop() }
    }

    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1000)
            secondsLeft -= 1
        }
    }

    val proximity by controller.targetProximity.collectAsState()
    val label = smoothedRssiToProximityLabel(proximity?.smoothedRssi ?: -90.0, previousRssi)
    LaunchedEffect(proximity) {
        proximity?.let {
            vibrateForProximity(context, it.smoothedRssi)
            previousRssi = it.smoothedRssi
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Guided sweep") },
                navigationIcon = { IconButton(onClick = onBack) { Text("<") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Time remaining: ${secondsLeft}s", style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { secondsLeft / SWEEP_DURATION_S.toFloat() }, modifier = Modifier.fillMaxWidth())

            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(label, style = MaterialTheme.typography.headlineMedium)
                    val fraction = rssiToProximityFraction(proximity?.smoothedRssi ?: -95.0)
                    LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Move slowly. The signal is noisy -- walk toward where it gets consistently stronger, not just one reading.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            val family = TrackerFamily.entries.find { it.id == familyId }
            if (targetIdentityKey != null && family != null) {
                Button(onClick = {
                    scope.launch {
                        playSoundResult = when (controller.playSound(family, targetIdentityKey)) {
                            ManualSweepController.PlaySoundResult.SUCCEEDED -> "Sound requested -- listen for it nearby."
                            ManualSweepController.PlaySoundResult.NOT_SUPPORTED_FOR_FAMILY -> "No publicly documented non-owner sound method for this tracker type. Try the manufacturer's own detector app."
                            ManualSweepController.PlaySoundResult.DEVICE_NOT_IN_RANGE -> "Haven't heard this tracker recently enough to connect to it -- keep searching."
                            ManualSweepController.PlaySoundResult.FAILED -> "Couldn't make it play a sound. This is best-effort and may not work on every accessory."
                        }
                    }
                }) { Text("Try to play a sound") }
                playSoundResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }

            Divider()
            Text("Search tips", style = MaterialTheme.typography.titleMedium)
            Text(
                "Check pockets, bags, and jacket linings. If you were recently in a vehicle, check under seats, in seat pockets, the trunk/boot, wheel wells, and the bumper/license plate area, inside and under the vehicle.",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun bleRuntimePermissions(): Array<String> {
    val permissions = mutableListOf<String>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        permissions += android.Manifest.permission.BLUETOOTH_SCAN
        permissions += android.Manifest.permission.BLUETOOTH_CONNECT
    }
    return permissions.toTypedArray()
}

private fun vibrateForProximity(context: Context, rssi: Double) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
    } else {
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    val strength = rssiToProximityFraction(rssi)
    val amplitude = (strength * 255).toInt().coerceIn(10, 255)
    runCatching { vibrator.vibrate(VibrationEffect.createOneShot(80, amplitude)) }
}
