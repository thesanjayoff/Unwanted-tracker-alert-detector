package org.nizhal.app.ui

import android.content.Intent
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.launch
import org.nizhal.app.NizhalApplication
import org.nizhal.app.R
import org.nizhal.app.data.db.EvidenceNoteEntity
import org.nizhal.app.export.EvidenceEncryption
import org.nizhal.app.export.PdfExporter

@Composable
fun EvidenceScreen(identityKey: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as NizhalApplication
    val scope = rememberCoroutineScope()

    var notes by remember { mutableStateOf<List<EvidenceNoteEntity>>(emptyList()) }
    var noteText by remember { mutableStateOf("") }
    var pendingPhotoFile by remember { mutableStateOf<File?>(null) }
    var protectWithPassword by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(identityKey) { notes = app.repository.evidenceFor(identityKey) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingPhotoFile
        if (success && file != null) {
            scope.launch {
                app.repository.addEvidenceNote(identityKey, System.currentTimeMillis() / 1000.0, null, "evidence_photos/${file.name}")
                notes = app.repository.evidenceFor(identityKey)
            }
        }
    }

    val shareChooserTitle = stringResource(R.string.evidence_share_chooser_title)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.evidence_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Text(stringResource(R.string.evidence_back)) } },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.evidence_privacy_note),
                style = MaterialTheme.typography.bodySmall,
            )

            OutlinedButton(onClick = {
                val dir = File(context.filesDir, "evidence_photos").apply { mkdirs() }
                val file = File(dir, "photo_${System.currentTimeMillis()}.jpg")
                pendingPhotoFile = file
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                runCatching { cameraLauncher.launch(uri) }
            }) { Text(stringResource(R.string.evidence_take_photo)) }

            OutlinedTextField(value = noteText, onValueChange = { noteText = it }, label = { Text(stringResource(R.string.evidence_add_note_label)) }, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                if (noteText.isNotBlank()) {
                    scope.launch {
                        app.repository.addEvidenceNote(identityKey, System.currentTimeMillis() / 1000.0, noteText, null)
                        noteText = ""
                        notes = app.repository.evidenceFor(identityKey)
                    }
                }
            }) { Text(stringResource(R.string.evidence_save_note)) }

            Divider()
            Text(stringResource(R.string.evidence_saved_count, notes.size), style = MaterialTheme.typography.titleMedium)
            for (note in notes) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        note.note?.let { Text(it) }
                        note.photoPath?.let { Text(stringResource(R.string.evidence_photo_label, it), style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }

            Divider()
            Text(stringResource(R.string.evidence_export_title), style = MaterialTheme.typography.titleMedium)
            Row2(
                label = stringResource(R.string.evidence_protect_password),
                checked = protectWithPassword,
                onCheckedChange = { protectWithPassword = it },
            )
            if (protectWithPassword) {
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text(stringResource(R.string.evidence_password_label)) }, modifier = Modifier.fillMaxWidth())
            }

            Button(onClick = {
                scope.launch {
                    val sightings = app.repository.sightingsFor(identityKey)
                    val alerts = app.repository.alertsFor(identityKey)
                    var file = PdfExporter.export(context, identityKey, sightings, alerts, notes)
                    if (protectWithPassword && password.isNotBlank()) {
                        file = EvidenceEncryption.encryptFile(file, password.toCharArray())
                    }
                    exportStatus = context.getString(R.string.evidence_exported, file.name)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = if (file.extension == "pdf") "application/pdf" else "application/octet-stream"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { context.startActivity(Intent.createChooser(shareIntent, shareChooserTitle)) }
                }
            }) { Text(stringResource(R.string.evidence_export_share_button)) }
            exportStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            if (protectWithPassword) {
                Text(
                    stringResource(R.string.evidence_password_protected_note),
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}

@Composable
private fun Row2(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    androidx.compose.foundation.layout.Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(label, modifier = Modifier.fillMaxWidth(0.8f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
