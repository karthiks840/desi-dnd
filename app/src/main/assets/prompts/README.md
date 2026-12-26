# Dharma & Dice — LLM prompt templates

Every `.md` file in this folder is sent to the LLM **verbatim** (only the
placeholders below are substituted, and the file is trimmed of leading /
trailing whitespace). Tune the wording freely — this folder is the single
source of truth for what the models are told.

Files are bundled into the APK under `assets/prompts/` and loaded by
`com.example.test1.game.prompts.AssetPromptSource`. **Edit → rebuild →
reinstall**; there is no runtime override.

## Files

| File | Sent to | Purpose |
|---|---|---|
| `world-spine-system.md` | sarvam-105b | Spine kickoff: builds the 5–7 MAIN scene spine as strict JSON. |
| `world-spine-user.md` | sarvam-105b | Spine kickoff user message (story title / setting / backstory). |
| `world-fill-system.md` | sarvam-105b | Node fill: SUB nodes, treasures, obstacles between two MAIN scenes. |
| `world-fill-user.md` | sarvam-105b | Node fill user message (which two MAIN scenes to bridge). |
| `narration-system.md` | sarvam-105b-conversations | Turn narrator persona (the DM voice every turn). |

## Placeholders

| Placeholder | File | Filled with |
|---|---|---|
| `{title}` | `world-spine-user.md`, `world-fill-user.md` | Story title |
| `{setting}` | `world-spine-user.md` | Story setting (empty → Kotlin substitutes "Invent a setting rooted in Indian epic or history.") |
| `{backstory}` | `world-spine-user.md` | Story backstory (empty → Kotlin substitutes "Invent the situation that leads into the first scene.") |
| `{from}`, `{to}` | `world-fill-user.md` | MAIN scene titles the fill bridges |
| `{language}` | `narration-system.md` | Session language code (e.g. `en-IN`, `hi-IN`) |

Placeholders are plain literal `{name}` tokens — `String.replace` in
`GenerationPrompts` / `TurnOrchestrator`. Any other `{...}` text in a file
is sent to the model untouched (the JSON schemas rely on this).

## Rules of thumb

- The world-gen prompts demand **strict JSON** and forbid game math —
  dice, HP, targets and pass/fail rules are owned by Kotlin
  (`HazardPlanner`). Do not ask the model for numbers it must not own.
- `narration-system.md` must keep the "never mention dice or game
  mechanics" contract: the turn brief carries the final outcomes and the
  narrator only describes them.
- The per-turn **brief** (scene, hero HP, dice outcome, destination
  grounding) is assembled dynamically in `TurnOrchestrator.buildTurnBrief`
  — it is data, not a template, so it stays in Kotlin.

## Adding a new prompt

1. Create `<name>.md` here.
2. Call `prompts.template("<name>")` from the Kotlin that builds the
   request (`GenerationPrompts`, `TurnOrchestrator`, or a new builder).
3. Pin the wiring with a unit test (see the marker-returning
   `PromptSource { "MARKER:$it" }` fakes in `TurnOrchestratorTest` /
   `StoryGeneratorWorkerTest` for the pattern).