package com.jt.dnd.ui.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jt.dnd.ui.setup.SessionSetupEvent.SessionCreated

/**
 * The session setup table: name the table, pick its language, fill 2–4
 * seats (each player's name + hero class), then Begin. The story row is
 * shown so players know which tale they're setting up.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SessionSetupScreen(
    onBegin: (Long) -> Unit,
    onBack: () -> Unit,
    onDmProfiles: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: SessionSetupViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val events by viewModel.events.collectAsState()

    LaunchedEffect(events) {
        val event = events ?: return@LaunchedEffect
        when (event) {
            is SessionCreated -> {
                viewModel.consumeEvent()
                onBegin(event.sessionId)
            }
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Set the Table") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Text("←", style = MaterialTheme.typography.titleLarge)
                    }
                },
                actions = {
                    TextButton(onClick = onDmProfiles) { Text("DM Profiles") }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            state.story?.let { story ->
                Text(
                    story.title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                story.setting.takeIf { it.isNotBlank() }?.let { setting ->
                    Text(
                        setting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = state.sessionName,
                onValueChange = viewModel::setSessionName,
                label = { Text("Session name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Table language", style = MaterialTheme.typography.titleSmall)
            LanguagePicker(
                selected = state.languageCode,
                onSelect = viewModel::setLanguage,
            )

            state.seats.forEachIndexed { index, seat ->
                SeatEditor(
                    seat = seat,
                    classes = state.classes,
                    onNameChange = { name ->
                        viewModel.updateSeat(index, seat.copy(name = name))
                    },
                    onLanguageChange = { language ->
                        viewModel.updateSeat(index, seat.copy(languageCode = language))
                    },
                    onClassChange = { classId ->
                        viewModel.updateSeat(index, seat.copy(classId = classId))
                    },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = viewModel::addSeat,
                    enabled = state.seats.size < SessionSetupViewModel.MAX_SEATS,
                ) { Text("Add player") }
                OutlinedButton(
                    onClick = viewModel::removeSeat,
                    enabled = state.seats.size > SessionSetupViewModel.MIN_SEATS,
                ) { Text("Remove player") }
            }

            state.error?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = viewModel::createSession,
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (state.busy) "Setting…" else "Begin the tale")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguagePicker(
    selected: String,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = SessionSetupViewModel.LANGUAGE_OPTIONS
                .firstOrNull { it.first == selected }?.second
                ?: selected,
            onValueChange = {},
            readOnly = true,
            label = { Text("Language") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(androidx.compose.material3.ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SessionSetupViewModel.LANGUAGE_OPTIONS.forEach { (code, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        onSelect(code)
                        expanded = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SeatEditor(
    seat: SeatUi,
    classes: List<com.jt.dnd.data.local.entity.CharacterClass>,
    onNameChange: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onClassChange: (Long) -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Seat", style = MaterialTheme.typography.labelMedium)
            OutlinedTextField(
                value = seat.name,
                onValueChange = onNameChange,
                label = { Text("Player name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                val selectedClass = classes.firstOrNull { it.id == seat.classId }
                OutlinedTextField(
                    value = selectedClass?.let { "${it.className} — ${it.description}" } ?: "",
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Hero class") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                    modifier = Modifier
                        .menuAnchor(androidx.compose.material3.ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                        .fillMaxWidth(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    classes.forEach { klass ->
                        DropdownMenuItem(
                            text = { Text("${klass.className} — ${klass.description}") },
                            onClick = {
                                onClassChange(klass.id)
                                expanded = false
                            },
                        )
                    }
                }
            }
            // All ten table languages as quick-pick chips, flowing across as
            // many rows as the card width needs — every option stays visible.
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SessionSetupViewModel.LANGUAGE_OPTIONS.forEach { (code, label) ->
                    OutlinedButton(
                        onClick = { onLanguageChange(code) },
                    ) {
                        Text(
                            if (seat.languageCode == code) "✓ $label" else label,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}
