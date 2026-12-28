package com.jt.dnd.ui.library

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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jt.dnd.data.local.dao.SagaRow
import com.jt.dnd.data.local.entity.Story
import com.jt.dnd.model.GenStatus

/**
 * The story library shelf: every blueprint with its generation status, a
 * Play button for READY stories, a Remix button for any story, and the
 * "New Story" entry point that queues the spine kickoff the worker drains.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenProgress: (Long) -> Unit,
    onPlay: (Long) -> Unit,
    onResumeSaga: (Long) -> Unit,
    onDmProfiles: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val events by viewModel.events.collectAsState()

    LaunchedEffect(events) {
        val event = events ?: return@LaunchedEffect
        when (event) {
            is LibraryEvent.StoryCreated -> {
                viewModel.consumeEvent()
                onOpenProgress(event.storyId)
            }

            is LibraryEvent.ResumeSaga -> {
                viewModel.consumeEvent()
                onResumeSaga(event.sessionId)
            }
        }
    }

    var showNewStoryDialog by remember { mutableStateOf(false) }
    var remixTarget by remember { mutableStateOf<Story?>(null) }
    var sagaMenuTarget by remember { mutableStateOf<SagaRow?>(null) }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Dharma & Dice") },
                actions = {
                    TextButton(onClick = onDmProfiles) { Text("DM Profiles") }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showNewStoryDialog = true }) {
                Text("New Story")
            }
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.loading && state.entries.isEmpty()) {
                item { Text("Consulting the archives…", style = MaterialTheme.typography.bodyMedium) }
            }
            if (state.sagas.isNotEmpty()) {
                item {
                    Text(
                        "Your Sagas",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(state.sagas, key = { "saga-${it.sessionId}" }) { saga ->
                    SagaCard(
                        saga = saga,
                        onResume = { onResumeSaga(saga.sessionId) },
                        onLongPress = { sagaMenuTarget = saga },
                    )
                }
            }
            items(state.entries, key = { it.story.id }) { entry ->
                StoryCard(
                    entry = entry,
                    onPlay = { onPlay(entry.story.id) },
                    onProgress = { onOpenProgress(entry.story.id) },
                    onRemix = { remixTarget = entry.story },
                    onRate = { rating -> viewModel.rateStory(entry.story.id, rating) },
                )
            }
        }
    }

    if (showNewStoryDialog) {
        NewStoryDialog(
            onCreate = { title, setting, backstory ->
                showNewStoryDialog = false
                viewModel.createStory(title, setting, backstory)
            },
            onDismiss = { showNewStoryDialog = false },
        )
    }

    remixTarget?.let { story ->
        RemixDialog(
            defaultTitle = "${story.title} (Remix)",
            onRemix = { title ->
                remixTarget = null
                viewModel.remixStory(story.id, title)
            },
            onDismiss = { remixTarget = null },
        )
    }

    sagaMenuTarget?.let { saga ->
        AlertDialog(
            onDismissRequest = { sagaMenuTarget = null },
            title = { Text(saga.sessionName) },
            text = { Text("What should become of this saga?") },
            confirmButton = {
                TextButton(onClick = {
                    sagaMenuTarget = null
                    viewModel.completeSaga(saga.sessionId)
                }) { Text("Mark complete") }
            },
            dismissButton = {
                TextButton(onClick = {
                    sagaMenuTarget = null
                    viewModel.abandonSaga(saga.sessionId)
                }) { Text("Abandon") }
            },
        )
    }
}

/**
 * One resumable campaign row. Tap resumes the saga; long-press opens the
 * complete/abandon menu. Compact: name over story·scene context.
 */
@Composable
private fun SagaCard(
    saga: SagaRow,
    onResume: () -> Unit,
    onLongPress: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onResume, onLongClick = onLongPress),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                saga.sessionName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val scene = saga.currentNodeTitle
            Text(
                buildString {
                    append(saga.storyTitle)
                    if (scene != null) {
                        append(" · ")
                        append(scene)
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StoryCard(
    entry: LibraryEntry,
    onPlay: () -> Unit,
    onProgress: () -> Unit,
    onRemix: () -> Unit,
    onRate: (Float) -> Unit,
) {
    val story = entry.story
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(story.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (story.setting.isNotBlank()) {
                Text(
                    story.setting,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AssistChip(
                    onClick = {},
                    enabled = false,
                    label = {
                        Text(
                            when (story.genStatus) {
                                GenStatus.READY -> "Ready"
                                GenStatus.FAILED -> "Failed"
                                else -> "Generating"
                            },
                        )
                    },
                )
                story.rating?.let { rating ->
                    Text(
                        "★ %.1f".format(rating),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            Text(entry.statusLine, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (story.genStatus) {
                    GenStatus.READY -> Button(onClick = onPlay) { Text("Play") }
                    GenStatus.FAILED -> Button(onClick = onProgress) { Text("Retry / Inspect") }
                    else -> OutlinedButton(onClick = onProgress) { Text("Progress") }
                }
                OutlinedButton(onClick = onRemix) { Text("Remix") }
                // Quick rating: 1..5 stars via chips keeps the shelf compact.
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    (1..5).forEach { star ->
                        TextButton(onClick = { onRate(star.toFloat()) }) {
                            Text(if (star <= (story.rating ?: 0f)) "★" else "☆")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewStoryDialog(
    onCreate: (String, String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var setting by remember { mutableStateOf("") }
    var backstory by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("A new tale") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = setting,
                    onValueChange = { setting = it },
                    label = { Text("Setting (e.g. ancient Lanka, Vikramshila…)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = backstory,
                    onValueChange = { backstory = it },
                    label = { Text("Backstory seed (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(title, setting, backstory) },
                enabled = title.isNotBlank(),
            ) { Text("Weave it") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}

@Composable
private fun RemixDialog(
    defaultTitle: String,
    onRemix: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(defaultTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remix this tale") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Remix title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(onClick = { onRemix(title) }, enabled = title.isNotBlank()) { Text("Deep-copy") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}