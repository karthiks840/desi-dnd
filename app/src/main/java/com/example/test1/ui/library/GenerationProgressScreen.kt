package com.example.test1.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.test1.model.GenStatus

/**
 * Generation progress for one story: headline + per-job list. Auto-unlocks
 * the "Set the table" button the moment the spine reaches READY (the D5
 * worker loop keeps filling in the background, but play can start as soon
 * as the spine exists).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenerationProgressScreen(
    onReady: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: GenerationProgressViewModel = viewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    LaunchedEffect(state.isReady) {
        if (state.isReady) onReady()
    }

    Scaffold(
        modifier = modifier,
        topBar = { TopAppBar(title = { Text(state.story?.title ?: "Generating…") }) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!state.isReady && !state.hasFailure) {
                        CircularProgressIndicator()
                    }
                    Text(state.headline, style = MaterialTheme.typography.titleMedium)
                    if (state.hasFailure) {
                        Text(
                            "The loom hiccuped. The Sutradhar may retry on its own, or you can head back and start fresh.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (state.isReady) {
                        Button(onClick = onReady) { Text("Set the table") }
                    }
                    OutlinedButton(onClick = onBack) { Text("Back to library") }
                }
            }

            if (state.jobs.isNotEmpty()) {
                Text("Threads being woven", style = MaterialTheme.typography.titleSmall)
                state.jobs.forEach { job ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                when (job.jobType) {
                                    com.example.test1.model.JobType.SPINE_KICKOFF -> "Spine kickoff"
                                    com.example.test1.model.JobType.NODE_FILL ->
                                        "Scene fill #${job.fromMainNodeId ?: "?"} → #${job.toMainNodeId ?: "?"}"
                                    com.example.test1.model.JobType.FILL_NODE_IMAGE ->
                                        "Scene art for node #${job.fromMainNodeId ?: "?"}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                job.status.name.lowercase().replace('_', ' ') +
                                    (job.errorMessage?.let { " — $it" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (job.status == GenStatus.FAILED) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}