package org.nizhal.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Divider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import org.nizhal.app.data.LocationTracker
import org.nizhal.app.data.db.ZoneEntity
import org.nizhal.app.permissions.PermissionsHelper

@Composable
fun OwnerAndZonesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    val scope = rememberCoroutineScope()
    val identities by app.repository.observeIdentities().collectAsState(initial = emptyList())
    val zones by app.repository.observeZones().collectAsState(initial = emptyList())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("My trackers & zones") },
                navigationIcon = { IconButton(onClick = onBack) { Text("<") } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Known & owned accessories", style = MaterialTheme.typography.titleMedium)
            Text(
                "Mark an accessory you own, or a friend/family member's accessory you expect to be near regularly, so it's excluded from alerts.",
                style = MaterialTheme.typography.bodySmall,
            )
            for (identity in identities) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(identityShortLabel(identity.identityKey), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                when {
                                    identity.isOwner -> "Marked as yours"
                                    identity.isKnown -> "Marked as known: ${identity.knownLabel ?: ""}"
                                    else -> "Not yet reviewed"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row {
                            OutlinedButton(onClick = { scope.launch { app.repository.registerOwner(identity.identityKey, "My accessory") } }) {
                                Text("Mine")
                            }
                            OutlinedButton(onClick = {
                                scope.launch { app.repository.registerKnown(identity.identityKey, "Known", null) }
                            }) { Text("Known") }
                        }
                    }
                }
            }

            Divider()
            Text("Home & work zones", style = MaterialTheme.typography.titleMedium)
            Text(
                "A tracker seen only inside these zones is treated as stationary, not as following you.",
                style = MaterialTheme.typography.bodySmall,
            )
            for (zone in zones) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${zone.name}: %.4f, %.4f (radius %.0fm)".format(zone.lat, zone.lon, zone.radiusM))
                        OutlinedButton(onClick = { scope.launch { app.repository.deleteZone(zone.name) } }) { Text("Remove") }
                    }
                }
            }

            ZoneEditor(label = "home", onSave = { lat, lon, radius -> scope.launch { app.repository.upsertZone(ZoneEntity("home", lat, lon, radius)) } })
            ZoneEditor(label = "work", onSave = { lat, lon, radius -> scope.launch { app.repository.upsertZone(ZoneEntity("work", lat, lon, radius)) } })
        }
    }
}

@Composable
private fun ZoneEditor(label: String, onSave: (lat: Double, lon: Double, radius: Double) -> Unit) {
    val context = LocalContext.current
    var lat by remember { mutableStateOf("") }
    var lon by remember { mutableStateOf("") }
    var radius by remember { mutableStateOf("150") }

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Set $label zone", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = lat, onValueChange = { lat = it }, label = { Text("Latitude") }, modifier = Modifier.fillMaxWidth(0.5f))
                OutlinedTextField(value = lon, onValueChange = { lon = it }, label = { Text("Longitude") }, modifier = Modifier.fillMaxWidth())
            }
            OutlinedTextField(value = radius, onValueChange = { radius = it }, label = { Text("Radius (meters)") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (PermissionsHelper.foregroundLocationGranted(context)) {
                        val tracker = LocationTracker(context)
                        tracker.start(minIntervalMs = 0, minDistanceM = 0f)
                        tracker.currentLocation()?.let {
                            lat = it.lat.toString()
                            lon = it.lon.toString()
                        }
                        tracker.stop()
                    }
                }) { Text("Use current location") }
                Button(onClick = {
                    val latVal = lat.toDoubleOrNull()
                    val lonVal = lon.toDoubleOrNull()
                    val radiusVal = radius.toDoubleOrNull()
                    if (latVal != null && lonVal != null && radiusVal != null) onSave(latVal, lonVal, radiusVal)
                }) { Text("Save $label") }
            }
        }
    }
}
