# Dharma & Dice

A **local, pass-and-play, voice-first tabletop RPG** for Android, set in Indian epics and history.
Hand the phone around the table: each player presses their card, speaks an action aloud, and the
**Sutradhar** (the app's narrator) responds with spoken, in-fiction narration.

- **100% local play session state** — every dice roll, HP change, and move is decided by Kotlin
  code in a Room database on the device. The LLM only *narrates* and *routes*; it never calculates.
- **Sarvam AI stack only** — STT, intent routing, world generation, narration, and TTS all go
  through Sarvam endpoints (see [AI Pipeline](#ai-pipeline)).
- **Pass-and-play, 2–4 players**, one phone per table.
- **Ten table languages** — every seat picks its own (English, Hindi, Kannada, Tamil, Telugu,
  Bengali, Marathi, Malayalam, Gujarati, Punjabi); STT, narration, and TTS all follow the
  seat's language (see [Languages](#languages)).

---

## Table of contents

1. [User workflow](#user-workflow)
2. [The four screens](#the-four-screens)
3. [AI pipeline (how one turn works)](#ai-pipeline-how-one-turn-works)
4. [World generation pipeline](#world-generation-pipeline)
5. [Data model](#data-model)
6. [Project structure](#project-structure)
7. [Building & running](#building--running)
8. [Testing](#testing)
9. [Troubleshooting](#troubleshooting)

---

## User workflow

```mermaid
flowchart TD
    A["🏛️ Library<br/>(story shelf)"] -->|"Create / Remix a story"| B["⏳ Generation Progress<br/>(watch the weave)"]
    B -->|"Story READY"| C["🧩 Session Setup<br/>(2–4 seats, language per seat)"]
    C -->|"Begin session"| D["🎲 Play Table<br/>(three zones)"]
    D -->|"Session ends / back"| A

    B -.->|"Story FAILED"| B2["Retry or pick another story"]
    B2 -.-> A
```

Step by step:

1. **Library** — browse stories. Create one (topic + vibe), remix an existing one, or open a
   `READY` story. Each non-ready story shows a live status line ("Weaving the spine…",
   "Carving sub-scenes…", etc.).
2. **Generation Progress** — the app polls the generation queue in the background. When the
   story flips to `READY`, the screen navigates to Setup (and drops itself off the back stack).
3. **Session Setup** — name 2–4 players, assign a `CharacterClass` blueprint (Warrior, Healer,
   Spy, Scholar…) to each, and pick a **language** per seat from ten options (see
   [Languages](#languages)). Validated before the session is created; heroes start at full
   blueprint HP and zero karma.
4. **Play Table** — the three-zone game screen (details below). Pass the phone; the active
   player's card is highlighted.

### Languages

Each seat picks its own table language, and the whole turn pipeline follows that choice:
the STT transcription hint (`saaras:v4`), the narration language (`sarvam-105b-conversations`),
and the TTS language code (`bulbul:v4-flash`). Ten options:

| Language         | Code    | Language   | Code    |
|------------------|---------|------------|---------|
| English (India)  | `en-IN` | Telugu     | `te-IN` |
| Kannada          | `kn-IN` | Bengali    | `bn-IN` |
| Hindi            | `hi-IN` | Marathi    | `mr-IN` |
| Tamil            | `ta-IN` | Malayalam  | `ml-IN` |
| Gujarati         | `gu-IN` | Punjabi    | `pa-IN` |

Every seat card shows all ten languages as quick-pick chips (wrapping across rows), and a
dropdown offers the same list.

### The Play Table (three zones)

| Zone | What lives there |
|---|---|
| **Top — Sutradhar** | The narration text, a compact English subtitle line, the **Roll Dice** result widget, and the **hazard rule card** (revealed only when the router resolves an exit whose rule type isn't `NONE`). |
| **Middle — Players** | Up to 4 player cards side by side. Each card is a **Push-to-Talk** button for that player (hold to speak, release to commit, drag away to cancel). Each card also has a 📷 camera badge for a selfie avatar (UI-only, never persisted). |
| **Bottom — Focus panel** | Horizontal tabs: **Challenge** (current node's exits), **Stats** (hero sheets), **Powers** (class ability, display-only), **Map** (visited/current nodes from history + playhead). |

There are **no numbered exit menus**. Players state actions diegetically ("I slip through the
broken gate"), and choices stay inside the narration text.

---

## AI pipeline (how one turn works)

One turn is a strict pipeline owned by `TurnOrchestrator`. **Kotlin owns all math** — the LLM
never sees a chance of deciding HP, dice, or pass/fail.

```mermaid
sequenceDiagram
    actor P as Player
    participant UI as Play Table (Compose)
    participant VM as PlayTableViewModel
    participant STT as Sarvam STT<br/>saaras:v4
    participant PRISM as sarvam-prism<br/>(intent router)
    participant ENG as DiceRuleEngine<br/>(Kotlin, local)
    participant DB as Room (single txn)
    participant NARR as sarvam-105b-conversations<br/>(narrator)
    participant TTS as bulbul:v4-flash<br/>(voice)

    P->>UI: Hold player card (PTT), speak action
    UI->>VM: stopListening(audio bytes)
    VM->>STT: transcribe (keyterms = scene + exits)
    STT-->>VM: transcript

    VM->>PRISM: route transcript vs real exits + CUSTOM_INVESTIGATE
    alt prism picks a real exit
        PRISM-->>VM: Exit(exitId)
        VM->>ENG: roll exit rule (d6 + stat modifier)
        alt rule cleared
            ENG-->>VM: PASS → follow linked pathway
            VM->>ENG: roll pathway rule (if any)
        else rule failed
            ENG-->>VM: FAIL → party held at the threshold
        end
        VM->>NARR: narrate the outcome (dice results already fixed)
        NARR-->>VM: narration text
        VM->>DB: ONE transaction — HP, entity states, playhead,<br/>inventory, turn_history audit row
        VM->>TTS: synthesize narration
        TTS-->>UI: WAV playback (failure ⇒ text-only turn, never lost)
    else prism picks CUSTOM_INVESTIGATE
        PRISM-->>VM: Investigate
        VM->>NARR: narrate discovery (no dice, no movement)
        NARR-->>VM: narration text
        VM->>DB: transaction — history row only
    else transcript unclear
        PRISM-->>VM: NoAnswer
        VM-->>UI: ask the player to rephrase (no state change)
    end

    UI->>UI: hazard rule card revealed only when<br/>matched exit rule_type ≠ NONE
```

Key rules:

- **Typed fallback**: if the player types instead of speaking, the STT hop is skipped entirely
  (`TurnInput.prefilledTranscript`) — everything downstream is identical.
- **Narration before commit**: narration is generated *before* the transaction so the audit row
  carries the exact text that was spoken. TTS runs *after* the commit, so a TTS outage can never
  lose a turn.
- **Hazard gating**: the ViewModel looks up the matched exit; the rule card appears only when its
  `ruleType != NONE` (and no pathway rule contradicts). Logic lives in
  `PlayTableLogic.hazardRuleType`.
- **Speaker rotation**: after each committed turn, the next player's PTT becomes active.

---

## World generation pipeline

Stories are built in the background by `StoryGeneratorWorker`, which polls the
`generation_jobs` queue:

```mermaid
flowchart TD
    A["User creates story"] --> B["Enqueue SPINE_KICKOFF job"]
    B --> C{"sarvam-105b returns<br/>valid JSON?"}
    C -->|"yes"| D["Insert MAIN spine nodes + exits<br/>mark spine ready"]
    D --> E["Enqueue one NODE_FILL job<br/>per spine segment"]
    E --> F["NODE_FILL: sarvam-105b fleshes out<br/>SUB nodes, obstacles, treasures,<br/>pathway rules"]
    F --> G{"All jobs done?"}
    G -->|"yes"| H["Story → READY 🎉"]
    G -->|"no"| F

    C -->|"no / network error"| I["markJobFailure"]
    I --> J{"retry_count < 3?"}
    J -->|"yes"| B2["Re-queue as PENDING"]
    J -->|"no"| K["Story → FAILED"]

    L["Missing / invalid key<br/>or exhausted quota"] --> K
```

- **SPINE_KICKOFF** — asks `sarvam-105b` for the main spine of the tale, inserts the MAIN nodes
  and their exits, then enqueues one `NODE_FILL` job per spine segment.
- **NODE_FILL** — fleshes out one segment: SUB nodes, obstacles, treasures, and the linked
  pathway rules that turns will later use.
- **Retry budget**: transient failures re-queue (max 3 attempts total); key/quota problems fail
  immediately with a typed error.

---

## Data model

One Room database (`dharma_dice.db`), two layers:

```mermaid
flowchart LR
    subgraph Blueprint["Blueprint layer (read-only during play)"]
        Story --> StoryNode
        StoryNode --> NodeExit
        StoryNode --> Obstacle
        NodeExit --> Pathway
        StoryNode --> Treasure
        CC["CharacterClass<br/>(blueprint)"]
        GJ["GenerationJob"]
    end

    subgraph Session["Session layer (fresh per group, all mutations)"]
        Player --> PIS["PlayerInSession"]
        Session --> PIS
        PIS --> SPCH["SessionPlayerCharacter<br/>(hp, karma, stats)"]
        CC -.->|class chosen at setup| SPCH
        Session --> SES["SessionEntityState<br/>(obstacles/treasures progress)"]
        Session --> INV["SessionInventory"]
        Session --> TH["TurnHistory<br/>(audit: transcript, dice,<br/>verdict, narration)"]
    end
```

- Naming convention: **English RPG terms only** in code identifiers (`strength`, `wisdom`,
  `charisma`, `hp`, `karma`, `Warrior`, `Healer`, `Spy`, `Scholar`). Indian flavor lives only in
  story text, names, and settings.
- Every turn commits HP / entity states / playhead / inventory / history in **one transaction**.
- Foreign keys are enforced per connection (`PRAGMA foreign_keys = ON`).
- Selfie avatars are `Bitmap`s held in UI state only — the schema is untouched by D6 features.

---

## Project structure

```
app/src/main/java/com/jt/dnd/
├── data/
│   ├── local/          Room: entities, DAOs, converters, demo seeder
│   └── remote/         Sarvam client (STT, prism, chat, TTS), DTOs, error mapper
├── game/
│   ├── engine/         DiceRuleEngine — all dice/HP math lives here (Kotlin-owned)
│   ├── generation/     StoryGeneratorWorker + queue store
│   └── turn/           TurnOrchestrator, TurnStore, TurnInput/TurnResult
├── model/              Enums & domain types (StatType, RuleType, GenStatus, …)
└── ui/
    ├── AppGraph.kt     Dependency locator (lazy Sarvam client)
    ├── DharmaDiceNavHost.kt   Navigation: library → progress → setup → play
    ├── voice/          PttRecorder (WebM/Opus) + WavAudioPlayer (AudioTrack)
    ├── library/        LibraryScreen + GenerationProgressScreen (+ VMs)
    ├── setup/          SessionSetupScreen + VM
    └── play/           PlayTableScreen, PlayTableViewModel, PlayTableLogic
```

### Sarvam endpoints in use

| Purpose | Model / endpoint |
|---|---|
| Speech-to-text | `saaras:v4` → `/speech-to-text` (≤ 30 s, keyterms boost) |
| Intent routing | `sarvam-prism` → `/v2/systemone` (real exits + `CUSTOM_INVESTIGATE`) |
| World generation | `sarvam-105b` → `/v2/chat/completions` (structured JSON) |
| Narration | `sarvam-105b-conversations` → `/v2/chat/completions` |
| Text-to-speech | `bulbul:v4-flash` → `/text-to-speech` (≤ 2 500 chars, WAV out) |

---

## Building & running

**Requirements:** JDK 17+, Android SDK (compileSdk 37, minSdk 34), Gradle 9.6 via wrapper.

1. **API keys** — copy the template and fill in your keys. `local.properties` is gitignored, so
   it is never committed; keys are injected as `BuildConfig` fields at build time:

   ```bash
   cp local.properties.example local.properties
   ```

   ```properties
   SARVAM_API_KEY=your_sarvam_key_here     # required — voice turns + story generation
   GEMINI_API_KEY=your_gemini_key_here     # optional — scene-art generation
   ```

   If a key is missing, the app still builds and runs — the affected features fail gracefully
   with a typed error instead of crashing. Never hardcode keys, and never commit
   `local.properties` (if one is ever pushed by mistake, rotate the key at the provider).

2. **Permissions** — the manifest declares `INTERNET` and `RECORD_AUDIO`; the mic prompt is
   requested at runtime the first time a player holds PTT.

3. **Build & install:**

   ```bash
   ./gradlew :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

   Or open the project in Android Studio and run `app`.

---

## Testing

```bash
./gradlew :app:testDebugUnitTest
```

- 195 unit tests, JUnit only (no Robolectric needed for the logic layers).
- Pure helpers are unit-tested directly: `PlayTableLogic`, `SessionSetupViewModel.validate`,
  `GenerationProgressViewModel.headlineFor`, `LibraryViewModel.statusLineFor`.
- Remote calls are covered with Ktor `MockEngine`; repository tests use fakes.

---

## Troubleshooting

| Symptom | Likely cause / fix |
|---|---|
| "Missing API key" / typed auth error on a turn or during generation | `SARVAM_API_KEY` absent from `local.properties` — add it, then rebuild. |
| Generation stuck at "Weaving the spine…" | Check the job queue: key/quota errors fail fast; transient errors retry up to 3×. Look for a FAILED story in the Library and retry. |
| PTT records nothing | Mic permission denied — grant it in system settings, then hold the card again. |
| Turn works but no voice | TTS failure is non-fatal by design: the turn still commits and shows text. Check quota / narration length (≤ 2 500 chars). |
| "Drag away to cancel" fires accidentally | The gesture cancels only if the finger leaves the card bounds before release; keep the thumb on the card. |
| App wipes local data after an update | Dev-only `fallbackToDestructiveMigration` — schema changes during early deliverables reset the DB. |

---

*D6 is the current deliverable. All D1–D5 (data, engine, generation, turn pipeline, repository)
are complete and approved.*
