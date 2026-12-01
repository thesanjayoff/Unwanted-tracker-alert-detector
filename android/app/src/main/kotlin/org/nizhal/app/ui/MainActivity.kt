package org.nizhal.app.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import org.nizhal.app.BuildConfig
import org.nizhal.app.NizhalApplication
import org.nizhal.app.R
import org.nizhal.app.ui.theme.NizhalTheme

/**
 * Hosts the whole navigation graph. Extends FragmentActivity (not plain
 * ComponentActivity) because the optional app-lock uses
 * androidx.biometric's BiometricPrompt, which requires one.
 */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = applicationContext as NizhalApplication
        val startDestination = if (app.settings.onboardingComplete) Routes.HOME else Routes.ONBOARDING

        setContent {
            NizhalTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    var unlocked by remember { mutableStateOf(!app.settings.appLockEnabled) }
                    if (!unlocked) {
                        LockScreen(onUnlock = { unlocked = true })
                    } else {
                        NizhalNavHost(startDestination = startDestination)
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun LockScreen(onUnlock: () -> Unit) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.app_locked, BuildConfig.APP_NAME))
            Button(onClick = {
                if (AppLock.isAvailable(this@MainActivity)) {
                    AppLock.authenticate(this@MainActivity) { success -> if (success) onUnlock() }
                } else {
                    onUnlock() // no screen lock set up on this device -- nothing to gate on
                }
            }) { Text(stringResource(R.string.unlock_button)) }
        }
    }
}
