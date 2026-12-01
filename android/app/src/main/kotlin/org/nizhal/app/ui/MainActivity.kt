package org.nizhal.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.nizhal.app.BuildConfig
import org.nizhal.app.ui.theme.NizhalTheme

/**
 * Minimal placeholder entry point so the app module builds end to end on
 * top of the data/service layers. Replaced by the full navigation graph
 * (home status, onboarding, alerts, settings, owner registration, zones,
 * manual sweep, safety guide, evidence export) in NizhalNavHost.kt.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NizhalTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    PlaceholderHome()
                }
            }
        }
    }
}

@Composable
private fun PlaceholderHome() {
    Box(modifier = Modifier.fillMaxSize()) {
        Text("${BuildConfig.APP_NAME} is starting up...")
    }
}
