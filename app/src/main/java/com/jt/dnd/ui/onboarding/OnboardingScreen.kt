package com.jt.dnd.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * First-launch welcome: four slides that explain the game and introduce the
 * four character types before the library is ever shown. Shown once —
 * [OnboardingStore] remembers the dismissal.
 */
@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    val pagerState = rememberPagerState(pageCount = { Slide.entries.size })
    val isLastPage = pagerState.currentPage == Slide.entries.lastIndex

    // Page jumps requested by the button go through a remembered target so
    // the scroll itself runs from a composable-scoped effect (LaunchedEffect
    // can never be called from inside an onClick lambda).
    var targetPage by remember { mutableStateOf(-1) }
    LaunchedEffect(targetPage) {
        if (targetPage >= 0) {
            pagerState.animateScrollToPage(targetPage)
        }
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 24.dp),
                pageContent = { page ->
                    when (Slide.entries[page]) {
                        Slide.WELCOME -> WelcomeSlide()
                        Slide.TURN_FLOW -> TurnFlowSlide()
                        Slide.CHARACTERS -> CharactersSlide()
                        Slide.BEHIND_THE_CURTAIN -> BehindTheCurtainSlide()
                    }
                },
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DotIndicator(
                    pageCount = Slide.entries.size,
                    currentPage = pagerState.currentPage,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    if (isLastPage) {
                        onFinished()
                    } else {
                        targetPage = pagerState.currentPage + 1
                    }
                }) {
                    Text(if (isLastPage) "Begin" else "Next")
                }
            }

            // Fixed-height slot for Skip: the last slide drops it, and
            // without the reserved height the dots/Next/Begin row would
            // sink to the bottom edge and lose alignment with the earlier
            // slides. Same slot on every page — the button never jumps.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(SKIP_SLOT_HEIGHT),
                contentAlignment = Alignment.Center,
            ) {
                if (!isLastPage) {
                    TextButton(onClick = onFinished) { Text("Skip") }
                }
            }
        }
    }
}

private enum class Slide { WELCOME, TURN_FLOW, CHARACTERS, BEHIND_THE_CURTAIN }

/** Skip slot height (48dp button + breathing room) held on every slide so
 *  the primary button keeps one fixed position throughout the pager. */
private val SKIP_SLOT_HEIGHT = 60.dp

@Composable
private fun WelcomeSlide() {
    SlideScaffold(
        title = "Welcome to Dharma & Dice",
        body = """
            A voice-first tabletop RPG inspired by Indian epics — and a
            pass-and-play table: one device, however many players around it.

            Your voice is the controller. Speak your intent, let the dice
            decide the odds, and listen as the Dungeon Master narrates what
            happens next. No menus, no spreadsheets — just the story.
        """.trimIndent(),
        contentDescription = "Welcome slide: Dharma and Dice is a voice-first tabletop RPG inspired by Indian epics, played pass-and-play on one device.",
    )
}

@Composable
private fun TurnFlowSlide() {
    SlideScaffold(
        title = "How a turn flows",
        body = """
            1. Hold the mic card on your player panel and speak your intent —
               what you say is what the Dungeon Master hears.

            2. When the moment calls for it, roll: two six-sided dice plus
               your character's stat, against the difficulty of the challenge.

            3. The outcome is narrated aloud and painted on the table.
               Then it is the next player's turn — same device, pass it along.
        """.trimIndent(),
        contentDescription = "Turn flow slide: hold the mic card and speak, roll two dice plus a stat when the moment calls for it, then listen to the narrated outcome.",
    )
}

@Composable
private fun CharactersSlide() {
    // Mirrors SlideScaffold's layout contract — centered title, 14dp gap,
    // vertically centered when it fits, scrollable when it doesn't — so
    // the role tiles sit in the same visual rhythm as the other slides.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .semantics {
                this.contentDescription = "Characters slide: choose a role — Warrior, Healer, Spy, or Scholar — each with one signature ability."
            },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "Choose your role",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        CharacterTile(
            name = "Warrior",
            detail = "Front-line protector. Unbreakable: brace against the next blow and halve its damage.",
        )
        Spacer(Modifier.height(10.dp))
        CharacterTile(
            name = "Healer",
            detail = "Keeps the party standing. Mending Light: restore 1d8 HP to one ally in your scene.",
        )
        Spacer(Modifier.height(10.dp))
        CharacterTile(
            name = "Spy",
            detail = "Slips past hazards, talks past trouble. Vanish: escape one hazard unharmed, unnoticed.",
        )
        Spacer(Modifier.height(10.dp))
        CharacterTile(
            name = "Scholar",
            detail = "Reads the world like a text. Second Sight: ask the Dungeon Master for one honest hint.",
        )
    }
}

@Composable
private fun CharacterTile(name: String, detail: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun BehindTheCurtainSlide() {
    SlideScaffold(
        title = "Behind the curtain",
        body = """
            Two AIs share the table so one device can feel like a whole crew:

            • Sarvam AI is the voice of the table — it listens to your
              push-to-talk, routes your intent, writes the narration, and
              speaks every outcome aloud.

            • Gemini paints the scenes — fresh artwork for each moment and
              each new location, drawn the first time you reach it.

            Set your players' photos from the player cards, pick a saga, and
            the dice are yours.
        """.trimIndent(),
        contentDescription = "Behind the curtain slide: Sarvam AI handles voice — listening, routing, narration and speech — while Gemini paints scene artwork. Set player photos and begin.",
    )
}

@Composable
private fun SlideScaffold(title: String, body: String, contentDescription: String) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .semantics { this.contentDescription = contentDescription },
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(14.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun DotIndicator(
    pageCount: Int,
    currentPage: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        repeat(pageCount) { index ->
            val selected = index == currentPage
            Box(
                modifier = Modifier
                    .size(if (selected) 10.dp else 8.dp)
                    .background(
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Gray.copy(alpha = 0.4f)
                        },
                        shape = CircleShape,
                    ),
            )
        }
    }
}