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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.nizhal.app.BuildConfig
import org.nizhal.app.NizhalApplication
import org.nizhal.app.R
import org.nizhal.app.ui.theme.NizhalTheme

private data class OnboardingStep(val title: String, val body: String)

@Composable
private fun onboardingSteps(): List<OnboardingStep> {
    val appName = BuildConfig.APP_NAME
    return listOf(
        OnboardingStep(
            stringResource(R.string.onboarding_step1_title, appName),
            stringResource(R.string.onboarding_step1_body, appName),
        ),
        OnboardingStep(
            stringResource(R.string.onboarding_step2_title),
            stringResource(R.string.onboarding_step2_body, appName),
        ),
        OnboardingStep(
            stringResource(R.string.onboarding_step3_title),
            stringResource(R.string.onboarding_step3_body, appName),
        ),
        OnboardingStep(
            stringResource(R.string.onboarding_step4_title),
            stringResource(R.string.onboarding_step4_body),
        ),
    )
}

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    var step by remember { mutableStateOf(0) }
    val steps = onboardingSteps()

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
            val current = steps[step]
            Text(current.title, style = MaterialTheme.typography.headlineSmall)
            Text(current.body, style = MaterialTheme.typography.bodyLarge)

            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (step < steps.lastIndex) {
                        step += 1
                    } else {
                        permissionLauncher.launch(requiredRuntimePermissions())
                    }
                },
            ) {
                Text(if (step < steps.lastIndex) stringResource(R.string.onboarding_next) else stringResource(R.string.onboarding_continue_permissions))
            }

            if (step == steps.lastIndex) {
                Text(
                    stringResource(R.string.onboarding_decline_note, BuildConfig.APP_NAME),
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
