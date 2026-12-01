package org.nizhal.app.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.nizhal.app.NizhalApplication
import org.nizhal.app.ui.theme.NizhalTheme

private data class OnboardingStep(val title: String, val body: String)

private val STEPS = listOf(
    OnboardingStep(
        "What Nizhal does",
        "Nizhal passively listens for Bluetooth location trackers (like AirTags, SmartTags, and similar accessories) and watches for one that keeps appearing everywhere you go. It never actively tracks or identifies other people -- it only reads what nearby accessories already broadcast.",
    ),
    OnboardingStep(
        "What it needs, and why",
        "Bluetooth access is needed to hear tracker advertisements. Location access is needed so Nizhal can tell whether a tracker followed you between different PLACES, not just that it was nearby once. Notifications are needed to alert you. None of this data ever leaves your device.",
    ),
    OnboardingStep(
        "Its limits -- please read this",
        "Nizhal can miss trackers (false negatives), especially ones using families it can't yet recognize, and it can occasionally flag something harmless as suspicious (false positives), especially on long bus or train rides. Treat every alert as something worth looking into, not as proof. You can adjust sensitivity in Settings at any time.",
    ),
    OnboardingStep(
        "If you are in danger",
        "If you believe you are being stalked or are in immediate danger, your safety comes first. Please see the Safety Guide in this app, and consider contacting the police (112) or a support helpline before doing anything else -- including before disabling or removing any tracker you find.",
    ),
)

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    var step by remember { mutableStateOf(0) }

    // Background location must be requested separately after foreground
    // location is already granted -- Android refuses a combined request.
    // That follow-up prompt lives on the Home screen ("enable background
    // scanning"), not here.
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        app.settings.onboardingComplete = true
        onDone()
    }

    NizhalTheme {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val current = STEPS[step]
            Text(current.title, style = MaterialTheme.typography.headlineSmall)
            Text(current.body, style = MaterialTheme.typography.bodyLarge)

            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (step < STEPS.lastIndex) {
                        step += 1
                    } else {
                        permissionLauncher.launch(requiredRuntimePermissions())
                    }
                },
            ) {
                Text(if (step < STEPS.lastIndex) "Next" else "Continue and choose permissions")
            }

            if (step == STEPS.lastIndex) {
                Text(
                    "You can decline any permission and still use Nizhal in a reduced mode -- see Settings for what changes.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

private fun requiredRuntimePermissions(): Array<String> {
    val permissions = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        permissions += Manifest.permission.BLUETOOTH_SCAN
        permissions += Manifest.permission.BLUETOOTH_CONNECT
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        permissions += Manifest.permission.POST_NOTIFICATIONS
    }
    return permissions.toTypedArray()
}
