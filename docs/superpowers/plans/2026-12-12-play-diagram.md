# Play Diagram Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A drawn play (Xs and Os) above the live game's play buttons that builds as the user picks a formation and a play, with a confirm button that snaps it.

**Architecture:** A pure layout object `PlayDiagram` in `:app` turns a playbook `Formation` and optional `Play` into marks in field coordinates; a Canvas composable draws them. `OffenseCall` / `DefenseCall` in `LiveGameScreen.kt` hold the picked play and send it from a confirm button instead of on chip tap.

**Tech Stack:** Kotlin, Jetpack Compose (Canvas), JUnit 4 (app unit tests).

**Spec:** `docs/superpowers/specs/2026-12-12-play-diagram-design.md`

## Global Constraints

- No change to `:engine`, `TuningTable`, playbook JSON or the save format.
- First read = `skillPlayers` order (WRs, then TEs, then backs), index `target.coerceIn(0, size - 1)`.
- "Run the coordinator's call", Spike and Kneel stay one tap.
- Confirm copy: offence **Run this play**, defence **Play this call**.
- Colours from `NdTheme.colors` only (pylon = first read / key line, chalk = players, chalkDim = the rest).
- Commit prefixes per AGENTS.md; footer `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Goal-line personnel has no receivers: the first read falls to a tight end, not a crash or a missing highlight (covered by the every-book test in Task 1).
2. A coordinator's call that names no play in the book (`nameOf` null) or a Clock call: the window shows the formation alone and nothing crashes; `PlayDiagram` is never handed `Playbooks.CLOCK` (Task 2 guard + test that `offense(CLOCK, null)` is not required: the UI picks the first book formation, as today).
3. `box = -1` and `rushers = 2`: still exactly 11 defenders (Task 1 every-book test).
4. The picked play must reset on each new snap and on a formation change (Task 2: `remember(ask)` and clear on formation pick).
5. Narrow phone portrait: the caption wraps rather than clipping; the canvas keeps its aspect (checked on device, Task 2).

---

### Task 1: `PlayDiagram` layout

**Files:**
- Create: `app/src/main/java/com/example/nflsimtext/ui/PlayDiagram.kt`
- Test: `app/src/test/java/com/example/nflsimtext/ui/PlayDiagramTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object PlayDiagram {
      enum class Kind { LINEMAN, QB, BACK, TIGHT_END, RECEIVER, DEFENDER }
      /** x across the field 0..1; y yards from the line of scrimmage, + downfield for the offence. */
      data class Spot(val x: Float, val y: Float)
      data class Man(val at: Spot, val kind: Kind, val key: Boolean = false)
      enum class LineKind { ROUTE, RUN, BLOCK, FAKE, BLITZ, MAN }
      data class Line(val points: List<Spot>, val kind: LineKind, val key: Boolean = false)
      data class Zone(val at: Spot, val rx: Float, val ry: Float)
      data class Drawing(val offense: List<Man>, val defense: List<Man>, val lines: List<Line>,
                         val zones: List<Zone>, val caption: String)
      fun offense(formation: Formation, play: Play?): Drawing
      fun defense(formation: Formation, play: Play?): Drawing
  }
  ```
  Defence drawings include a faint generic 11-personnel offence (`offense` list, no key) so man lines have someone to point at.

- [ ] **Step 1: Write the failing tests** (load books with `Playbooks.forScheme(id)` for every `OFF_*` / `DEF_*` id listed in `engine/src/main/resources/playbooks/`):
  - `everyOffensiveFormationFieldsEleven`: for each formation, `offense(f, null).offense.size == 11`, 5 `LINEMAN`, 1 `QB`, `BACK` = `personnel.backs`, `TIGHT_END` = `tightEnds`, `RECEIVER` = `receivers`; every `x in 0f..1f`; `lines` empty; caption == formation name.
  - `firstReadIsTheManTheEngineThrowsTo`: for every pass play, order = receivers + tight ends + backs as kinds; exactly one key `Man`, and its kind == `order[target.coerceIn(0, order.size - 1)]`. Spot check: West Coast "Singleback Doubles" / "Spacing" (target 4) → `BACK`.
  - `keptInBlockersMatchProtect`: pass play → count of `BLOCK` lines == `play.protect`; play action → exactly one `FAKE` line.
  - `runsDrawOneKeyCarrierLine`: run play → exactly one key `RUN` line; for `QB_SNEAK` and `QB_KEEP` its first point is the QB's spot.
  - `everyDefensiveCallFieldsEleven`: for each formation and play, `defense(f, p).defense.size == 11`; `BLITZ` lines == `p.rushers`; zones non-empty iff `!coverage.man`; `MAN` lines non-empty iff `coverage.man`; defenders at `y >= 10` == `coverage.deepDefenders`; caption contains formation and play names.

- [ ] **Step 2: Run, expect FAIL** — `./gradlew -q :app:testDebugUnitTest --tests '*PlayDiagramTest'` → unresolved `PlayDiagram`.

- [ ] **Step 3: Implement `PlayDiagram`.** Alignment from personnel plus formation-name keywords (case-insensitive): `Shotgun`/`Empty` QB at y = -5; `Pistol` QB -4 with the back at -7; else QB -1. `I-Form`/`Power I`/`Strong I`/`Pro Set` stack FB (-4) before RB (-7); `Strong I` offsets the FB. `Wing` puts a TE at y = -1 outside the tackle. Receivers: `Trips`/`Bunch`/`Quads` put 3+ to the right (`Bunch` tight), `Twins` two to one side, else split evenly. Routes: the key receiver runs the concept (flat, slant, stick, curl, out, dig, crosser, corner, post, go, seam; screen = behind the line), others run complements by depth. Runs: `outside` concepts bend to the edge; caption e.g. `"Singleback Doubles · Slant-Flat - slant, first read WR1"`. Defence: front sets line/linebacker counts (4-3, 3-4, nickel 4-2, dime 4-1, 3-3-5, goal line 6-2); `deepDefenders` safeties at y 12; `box` moves a safety to y 6 (+1) or a linebacker back (-1); rushers draw `BLITZ` lines from linebackers/DBs; `bracket` adds two `MAN` lines to the top receiver.

- [ ] **Step 4: Run, expect PASS** — same command.

- [ ] **Step 5: Commit** — `feat: lay out a drawn play from the play sheet`.

### Task 2: The window on the play-call card

**Files:**
- Create: `app/src/main/java/com/example/nflsimtext/ui/components/PlayDiagramView.kt`
- Modify: `app/src/main/java/com/example/nflsimtext/ui/LiveGameScreen.kt` (`OffenseCall`, `DefenseCall`, `PlayChips`)
- Modify: `docs/SPEC.md` (§5 "User control" paragraph), `docs/DECISIONS.md` (ADR: illustrative diagram from personnel + formation name; picking a play no longer snaps)

**Interfaces:**
- Consumes: `PlayDiagram.offense/defense`, `Drawing`.
- Produces: `@Composable fun PlayDiagramView(drawing: PlayDiagram.Drawing, title: String, modifier: Modifier = Modifier)` — a framed box: small label (`title`), Canvas ~180 dp tall, caption below.

- [ ] **Step 1: Build `PlayDiagramView`** — line of scrimmage as a turfLine stroke, offence as circles, defence as X glyphs, routes with arrowheads, blocks as a short T, zones as translucent ovals; content description = caption.
- [ ] **Step 2: Wire `OffenseCall`.** State: `formation` (as today), `picked: Play?` = `remember(ask) { null }`, cleared when a formation chip is tapped. Preview play = `picked ?: named?.second?.takeIf { named.first == formation }`. Window at the top of the card, title "Coordinator's call" when showing his play, else "Your call". Play chips select (`Chip(selected = name == picked?.name)`) instead of answering. When `picked != null`, a `PrimaryButton("Run this play")` directly under the window answers `Playbooks.offense(formation, picked)`, and the coordinator button becomes secondary. Spike and Kneel unchanged.
- [ ] **Step 3: Wire `DefenseCall`** the same way with **Play this call** → `Playbooks.defense(formation, picked)`.
- [ ] **Step 4: Update SPEC and DECISIONS.**
- [ ] **Step 5: Verify** — `./gradlew -q :app:testDebugUnitTest :app:assembleDebug` exit 0.
- [ ] **Step 6: Commit** — `feat: draw the play above the play call and snap it on confirm`.

### Task 3: Phone check, version, push

- [ ] Back up saves to `~/.cache/gridiron-phone-backup/2026-12-12-diagram/` (md5), install debug on R5CXB1GRTDZ, call plays in a live game: offence (run, pass, play action, goal line) and defence (zone, man, blitz). Screenshots reviewed. Restore saves, md5 match.
- [ ] `:engine:test :data:test :app:testDebugUnitTest` exit 0; secret scan; push branch; open PR.
