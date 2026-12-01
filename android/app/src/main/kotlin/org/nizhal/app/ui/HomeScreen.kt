package org.nizhal.app.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.nizhal.app.NizhalApplication
import org.nizhal.app.data.db.AlertEntity
import org.nizhal.app.data.db.SightingEntity
import org.nizhal.app.permissions.PermissionsHelper
import org.nizhal.app.service.ScanningForegroundService
import org.nizhal.detection.AlertLevel

@Composable
fun HomeScreen(
    onOpenAlert: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenOwnerAndZones: () -> Unit,
    onOpenSafetyGuide: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    var scanning by remember { mutableStateOf(app.settings.scanningEnabled) }
    val alerts by app.repository.observeAlerts().collectAsState(initial = emptyList())
    val recentSightings by app.repository.observeRecentSightingsWithLocation().collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(org.nizhal.app.BuildConfig.APP_NAME) },
                actions = {
                    IconButton(onClick = onOpenOwnerAndZones) { Text("My trackers") }
                    IconButton(onClick = onOpenSettings) { Text("Settings") }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusCard(scanning, PermissionsHelper.canScanAtAll(context))

            Button(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    val intent = Intent(context, ScanningForegroundService::class.java)
                    if (scanning) {
                        context.stopService(intent)
                    } else {
                        androidx.core.content.ContextCompat.startForegroundService(context, intent)
                    }
                    scanning = !scanning
                },
            ) {
                Text(if (scanning) "Stop scanning" else "Start scanning")
            }

            Text(
                "Nizhal can miss some trackers and can occasionally raise a false alarm, especially on shared transit. Treat alerts as something worth checking, not proof.",
                style = MaterialTheme.typography.bodySmall,
            )

            Button(modifier = Modifier.fillMaxWidth(), onClick = onOpenSafetyGuide) { Text("Safety guide & help resources") }

            Divider()
            Text("Recent sighting locations", style = MaterialTheme.typography.titleMedium)
            SightingMap(recentSightings)

            Divider()
            Text("Alert history", style = MaterialTheme.typography.titleMedium)
            if (alerts.isEmpty()) {
                Text("No alerts yet.", style = MaterialTheme.typography.bodyMedium)
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(alerts) { alert -> AlertRow(alert, onClick = { onOpenAlert(alert.id) }) }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(scanning: Boolean, canScan: Boolean) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(if (scanning) "Scanning for trackers" else "Not scanning", style = MaterialTheme.typography.titleMedium)
            if (!canScan) {
                Text(
                    "Bluetooth permission or Bluetooth itself isn't available right now -- open Settings for help.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun AlertRow(alert: AlertEntity, onClick: () -> Unit) {
    val level = AlertLevel.entries.find { it.id == alert.level } ?: AlertLevel.NONE
    Card(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(identityShortLabel(alert.identityKey), style = MaterialTheme.typography.bodyLarge)
                Text(level.displayName(), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/**
 * A deliberately simple scatter plot of recent sighting locations,
 * scaled to fit -- not a real street map. Using a tile-based map SDK
 * would mean adding Google Play Services (or an API key / network
 * dependency for OSM tiles), which conflicts with this app's "no cloud
 * services, no network permission" design. This view is enough to show
 * the SHAPE of where a tracker was seen relative to other sightings.
 */
@Composable
private fun SightingMap(sightings: List<SightingEntity>) {
    val points = sightings.mapNotNull { s -> if (s.lat != null && s.lon != null) s.lat to s.lon else null }
    Card(modifier = Modifier.fillMaxWidth().height(180.dp)) {
        if (points.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text("No location-tagged sightings yet.", modifier = Modifier.padding(16.dp))
            }
        } else {
            Canvas(modifier = Modifier.fillMaxSize().padding(12.dp).background(Color(0xFFEFF2FF), RoundedCornerShape(8.dp))) {
                drawScatter(points)
            }
        }
    }
}

private fun DrawScope.drawScatter(points: List<Pair<Double, Double>>) {
    val minLat = points.minOf { it.first }
    val maxLat = points.maxOf { it.first }
    val minLon = points.minOf { it.second }
    val maxLon = points.maxOf { it.second }
    val latSpan = (maxLat - minLat).takeIf { it > 1e-6 } ?: 1.0
    val lonSpan = (maxLon - minLon).takeIf { it > 1e-6 } ?: 1.0

    for ((lat, lon) in points) {
        val x = ((lon - minLon) / lonSpan * size.width).toFloat()
        val y = (size.height - (lat - minLat) / latSpan * size.height).toFloat()
        drawCircle(color = Color(0xFF4D7CFE), radius = 5f, center = androidx.compose.ui.geometry.Offset(x, y))
    }
}
