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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.nizhal.app.NizhalApplication
import org.nizhal.app.R
import org.nizhal.app.data.LocationTracker
import org.nizhal.app.data.db.ZoneEntity
import org.nizhal.app.permissions.PermissionsHelper

/** The stored [ZoneEntity.name] stays the stable English key ("home" /
 * "work") in the data layer; this maps it to a localized display label
 * for the UI only. */
@Composable
private fun zoneDisplayName(zoneKey: String): String = when (zoneKey) {
    "home" -> stringResource(R.string.owner_zones_home_label)
    "work" -> stringResource(R.string.owner_zones_work_label)
    else -> zoneKey
}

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
                title = { Text(stringResource(R.string.owner_zones_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Text(stringResource(R.string.owner_zones_back)) } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.owner_zones_known_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.owner_zones_known_body),
                style = MaterialTheme.typography.bodySmall,
            )
            for (identity in identities) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text(identityShortLabel(identity.identityKey), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                when {
                                    identity.isOwner -> stringResource(R.string.owner_zones_marked_yours)
                                    identity.isKnown -> stringResource(R.string.owner_zones_marked_known, identity.knownLabel ?: "")
                                    else -> stringResource(R.string.owner_zones_not_reviewed)
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row {
                            OutlinedButton(onClick = { scope.launch { app.repository.registerOwner(identity.identityKey, "My accessory") } }) {
                                Text(stringResource(R.string.owner_zones_mine_button))
                            }
                            OutlinedButton(onClick = {
                                scope.launch { app.repository.registerKnown(identity.identityKey, "Known", null) }
                            }) { Text(stringResource(R.string.owner_zones_known_button)) }
                        }
                    }
                }
            }

            Divider()
            Text(stringResource(R.string.owner_zones_zones_title), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.owner_zones_zones_body),
                style = MaterialTheme.typography.bodySmall,
            )
            for (zone in zones) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(R.string.owner_zones_zone_summary, zoneDisplayName(zone.name), zone.lat, zone.lon, zone.radiusM))
                        OutlinedButton(onClick = { scope.launch { app.repository.deleteZone(zone.name) } }) { Text(stringResource(R.string.owner_zones_remove)) }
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
    val displayLabel = zoneDisplayName(label)

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.owner_zones_set_zone, displayLabel), style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = lat, onValueChange = { lat = it }, label = { Text(stringResource(R.string.owner_zones_latitude)) }, modifier = Modifier.fillMaxWidth(0.5f))
                OutlinedTextField(value = lon, onValueChange = { lon = it }, label = { Text(stringResource(R.string.owner_zones_longitude)) }, modifier = Modifier.fillMaxWidth())
            }
            OutlinedTextField(value = radius, onValueChange = { radius = it }, label = { Text(stringResource(R.string.owner_zones_radius)) })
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
                }) { Text(stringResource(R.string.owner_zones_use_current_location)) }
                Button(onClick = {
                    val latVal = lat.toDoubleOrNull()
                    val lonVal = lon.toDoubleOrNull()
                    val radiusVal = radius.toDoubleOrNull()
                    if (latVal != null && lonVal != null && radiusVal != null) onSave(latVal, lonVal, radiusVal)
                }) { Text(stringResource(R.string.owner_zones_save_zone, displayLabel)) }
            }
        }
    }
}
