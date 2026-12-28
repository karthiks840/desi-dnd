package com.jt.dnd.ui.dmprofile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jt.dnd.ui.theme.Gold

/**
 * DM Style Profiles: pick the voice the Sutradhar narrates in. The three
 * curated presets are read-only — duplicate one to make an editable custom
 * copy — and custom profiles can be renamed, re-edited and deleted. The
 * active profile's style notes are appended to the narration system prompt
 * on every turn (see `TurnOrchestrator.narrationSystemPrompt`), always
 * after the base template, so the core guardrails can never be deleted.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DmProfileScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var profiles by remember { mutableStateOf(DmProfileStore.all(context)) }
    var activeId by remember { mutableStateOf(DmProfileStore.activeId(context)) }
    var createOpen by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<DmProfile?>(null) }
    var deleteTarget by remember { mutableStateOf<DmProfile?>(null) }

    fun refresh() {
        profiles = DmProfileStore.all(context)
        activeId = DmProfileStore.activeId(context)
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("DM Style Profiles") },
                navigationIcon = {
                    TextButton(onClick = onBack) {
                        Text("←", style = MaterialTheme.typography.titleLarge)
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(
                    "Choose the voice the Sutradhar narrates in. Presets are curated — " +
                        "duplicate one to make it yours. Style notes re-tone the narration; " +
                        "the core rules (language, no numbered choices, no game math) always hold.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(profiles, key = { it.id }) { profile ->
                ProfileCard(
                    profile = profile,
                    active = profile.id == activeId,
                    onSelect = {
                        DmProfileStore.setActive(context, profile.id)
                        refresh()
                    },
                    onDuplicate = {
                        DmProfileStore.duplicate(context, profile.id)
                        refresh()
                    },
                    onEdit = { editTarget = profile },
                    onDelete = { deleteTarget = profile },
                )
            }
            item {
                OutlinedButton(
                    onClick = { createOpen = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("New Profile")
                }
            }
        }
    }

    if (createOpen) {
        ProfileEditorDialog(
            initial = null,
            onSave = { name, notes ->
                DmProfileStore.create(context, name, notes)
                createOpen = false
                refresh()
            },
            onDismiss = { createOpen = false },
        )
    }

    editTarget?.let { target ->
        ProfileEditorDialog(
            initial = target,
            onSave = { name, notes ->
                DmProfileStore.updateCustom(context, target.id, name, notes)
                editTarget = null
                refresh()
            },
            onDismiss = { editTarget = null },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${target.name}\"?") },
            text = {
                Text("This custom voice will be gone. The table falls back to Classic Sutradhar if it was speaking.")
            },
            confirmButton = {
                TextButton(onClick = {
                    DmProfileStore.deleteCustom(context, target.id)
                    deleteTarget = null
                    refresh()
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Keep") }
            },
        )
    }
}

/**
 * One profile row. Tap makes it the table's voice; the action row offers
 * Duplicate for everyone and Edit/Delete for customs only.
 */
@Composable
private fun ProfileCard(
    profile: DmProfile,
    active: Boolean,
    onSelect: () -> Unit,
    onDuplicate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onSelect),
        border = if (active) BorderStroke(1.dp, Gold) else null,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    profile.name,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                when {
                    active -> Text(
                        "Speaking",
                        style = MaterialTheme.typography.labelSmall,
                        color = Gold,
                    )

                    profile.builtin -> Text(
                        "Preset",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (profile.tagline.isNotBlank()) {
                Text(
                    profile.tagline,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDuplicate) { Text("Duplicate") }
                if (!profile.builtin) {
                    TextButton(onClick = onEdit) { Text("Edit") }
                    TextButton(onClick = onDelete) { Text("Delete") }
                }
            }
        }
    }
}

/**
 * The create/edit form. `initial == null` creates; otherwise the custom
 * profile is renamed and its notes re-edited. Save stays disabled until
 * both fields carry something — a voice with no notes is just noise.
 */
@Composable
private fun ProfileEditorDialog(
    initial: DmProfile?,
    onSave: (name: String, notes: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var notes by remember { mutableStateOf(initial?.styleNotes ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New DM voice" else "Edit DM voice") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Style notes") },
                    minLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "These notes are appended to the narrator's instructions — voice only; " +
                        "the core rules always win.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, notes) },
                enabled = name.isNotBlank() && notes.isNotBlank(),
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
