# Roster Editor Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An in-app editor, opened from the title screen, that writes partial roster JSON files naming the league, conferences, playoff rounds, clubs, stadiums and players, with everything left blank staying the game's default.

**Architecture:** The format gains `slot`, `stadium`, three round names, and names-only files (data + engine). A pure-Kotlin `RosterDraft` in `:data` edits the JSON document directly, preserving everything it doesn't show. A Compose screen in `:app` edits a `RosterDraft`, autosaves it, and checks it with the real `LeagueImport`.

**Tech Stack:** Kotlin, kotlinx.serialization `JsonObject`, Jetpack Compose (existing `NdTheme` components), kotlin.test / JUnit 5.

**Spec:** `docs/superpowers/specs/2026-11-14-roster-editor-design.md`

## Global Constraints

- `:engine` imports no `android.*`; dependency direction `app → data → engine` (AGENTS.md 1, 3).
- No randomness or clock reads in `:engine` (AGENTS.md 2). Check uses a fixed seed `1L`.
- Model classes are immutable; `RosterDraft` edits return a new `RosterDraft` (AGENTS.md 5).
- No real player, club or league names anywhere in code, tests, template or docs. Use invented ones ("Sam Example", "Knights").
- Blank field = the game's default. Defaults come from `LeagueGenerator.teamSeeds` (`engine/src/main/resources/teams.json`).
- `slot` is a default abbreviation from `teams.json` (`NYS`, `BOS`, …).
- Player fields edited: `name` (required), `position` (required, one of `QB RB FB WR TE LT LG C RG RT EDGE DT LB CB S K P`), `overall` 40–99, `number` 0–99, `age` 20–45 — all optional except name/position.
- Save version 68 → 69 with a no-op `Step(68, …)` (SPEC 9.1).
- Every behavior change updates `docs/SPEC.md` §9.4 in the same commit (AGENTS.md 12).
- Commit prefixes `feat:` `fix:` `test:` `docs:` `refactor:`; co-author line `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Do not bump `versionCode` on this branch; that's a separate `chore:` at release.

## Review Focus

1. Abbreviation typed in lowercase or with spaces — stored trimmed and uppercased; all-blank reverts to the slot default (Task 3 test `abbreviations are trimmed and uppercased`).
2. Opening a file that isn't JSON (a CSV, garbage) — an error, and the current draft is left as it was (Task 3 `a file that is not JSON opens nothing`; Task 4 keeps the old draft on error).
3. Opening a file where two teams claim one slot, or a team that matches no slot — both kept in the output, the extra listed as "not shown in the editor" (Task 3 `a team with no slot of its own is kept and listed`).
4. Overall/number/age out of range or non-numeric — refused with a message, draft unchanged (Task 3 `out of range numbers are refused`).
5. App killed mid-edit — draft reloads exactly (Task 4 `RosterDraftFileTest`).

---

### Task 1: Playoff round names

**Files:**
- Modify: `engine/src/main/kotlin/com/nflsim/engine/model/LeagueNames.kt`
- Modify: `engine/src/main/kotlin/com/nflsim/engine/season/SeasonSimulator.kt:262-267` (`title`)
- Modify: `data/src/main/kotlin/com/nflsim/data/export/SeasonExporter.kt:208-214` (`weekLabel`)
- Modify: `data/src/main/kotlin/com/nflsim/data/SaveFormat.kt` (`CURRENT_SAVE_VERSION = 69`)
- Modify: `data/src/main/kotlin/com/nflsim/data/migration/Migrations.kt` (add `Step(68, "playoff rounds can be named (SPEC 9.4); nothing to move") { it }`)
- Test: `engine/src/test/kotlin/com/nflsim/engine/model/LeagueNamesTest.kt`

**Interfaces:**
- Produces: `LeagueNames(wildCard: String = "", divisional: String = "", conferenceChampionship: String = "")` new fields; `fun LeagueNames.conferenceChampionship(c: Conference): String` — blank → `"${conference(c)} championship"`; otherwise the given name with `{conference}` replaced by `conference(c)`.

- [ ] **Step 1: Write the failing tests** in `LeagueNamesTest`:

```kotlin
@Test
fun `rounds keep the game's names until a file names them`() {
    val n = LeagueNames()
    assertEquals("American championship", n.conferenceChampionship(Conference.AMERICAN))
}

@Test
fun `a conference championship name can carry the conference`() {
    val n = LeagueNames(conferences = mapOf(Conference.AMERICAN to ConferenceName("Eastern Conference", "Eastern")),
        conferenceChampionship = "{conference} Title Game")
    assertEquals("Eastern Title Game", n.conferenceChampionship(Conference.AMERICAN))
    assertEquals("Grand Final", LeagueNames(conferenceChampionship = "Grand Final").conferenceChampionship(Conference.CONTINENTAL))
}
```

- [ ] **Step 2: Run** `./gradlew :engine:test --tests '*LeagueNamesTest*'` — Expected: FAIL, unresolved `conferenceChampionship`.
- [ ] **Step 3: Implement** the fields and function. `SeasonSimulator.title` uses `names.wildCard.ifBlank { "Wild card round" }`, `names.divisional.ifBlank { "Divisional round" }`, `names.conferenceChampionship(conference ?: Conference.entries.first())`. `SeasonExporter.weekLabel` uses `wildCard.ifBlank { "Wild card" }`, `divisional.ifBlank { "Divisional" }`, `conferenceChampionship.replace("{conference}", "Conference").ifBlank { "Conference" }` for week +3. Grep `app/src/main` for other literal round names (`"Wild card"`, `"Divisional"`) and route them the same way.
- [ ] **Step 4: Bump** the save version and add the migration step.
- [ ] **Step 5: Run** `./gradlew :engine:test :data:test` — Expected: PASS (including `MigrationsTest` "every version before this build's has exactly one step").
- [ ] **Step 6: Commit** `feat: playoff rounds can be named` (body: save version 69, no-op migration; calibration bands unaffected).

---

### Task 2: Format additions — `slot`, `stadium`, round names, names-only files

**Files:**
- Modify: `data/src/main/kotlin/com/nflsim/data/roster/RosterJson.kt` (`Club`, `parse`, `leagueNames`, `template`)
- Modify: `data/src/main/kotlin/com/nflsim/data/roster/LeagueImport.kt` (`build` early return at ~line 57, `placeClubs`, team copy at ~line 91)
- Modify: `docs/SPEC.md` §9.4, `docs/ROSTERS.md`, `docs/DECISIONS.md`
- Test: `data/src/test/kotlin/com/nflsim/data/roster/LeagueImportTest.kt`

**Interfaces:**
- Consumes: Task 1's `LeagueNames` fields.
- Produces: `RosterJson.Club(..., slot: String? = null, stadium: String? = null)`. JSON keys: team `slot`, team `stadium` (string, or object with `name`); league `wildCard`, `divisional`, `conferenceChampionship`.

- [ ] **Step 1: Write the failing tests** in `LeagueImportTest`:

```kotlin
@Test
fun `a renamed club takes the slot it names, not the first in its division`() {
    val text = """{"teams":[{"slot":"BOS","abbrev":"BAY","nickname":"Knights","conference":"American","division":"East"}]}"""
    val league = assertNotNull(LeagueImport.build(text, 2026, 7L).league)
    val bay = league.teams.single { it.abbrev == "BAY" }
    assertEquals("Boston", bay.city)            // BOS slot's default city kept
    assertEquals("Knights", bay.nickname)
    assertEquals("New York", league.teams.single { it.abbrev == "NYS" }.city) // first slot untouched
}

@Test
fun `a stadium name replaces only the name`() {
    val text = """{"teams":[{"slot":"NYS","abbrev":"NYS","stadium":"Example Park"}]}"""
    val s = assertNotNull(LeagueImport.build(text, 2026, 7L).league).teams.single { it.abbrev == "NYS" }.stadium
    assertEquals("Example Park", s.name)
    assertEquals(82500, s.capacity)
}

@Test
fun `a file that only names things imports`() {
    val text = """{"league":{"name":"Example Football League","wildCard":"First Round"}}"""
    val r = LeagueImport.build(text, 2026, 7L)
    val league = assertNotNull(r.league, "${r.errors}")
    assertEquals("Example Football League", league.names.league)
    assertEquals("First Round", league.names.wildCard)
}

@Test
fun `a file that names nothing and lists nobody is still an error`() {
    assertNull(LeagueImport.build("""{"teams":[]}""", 2026, 7L).league)
}
```

- [ ] **Step 2: Run** `./gradlew :data:test --tests '*LeagueImportTest*'` — Expected: the four new tests FAIL.
- [ ] **Step 3: Implement.** `placeClubs` tries `base.teams.firstOrNull { free(it) && it.abbrev == club.slot }` before today's rules (a `slot` matching no default is a note, then today's rules). Team copy sets `stadium = club.stadium?.let { t.stadium.copy(name = it) } ?: t.stadium`. `build` continues with an empty player table when `names != null` or `clubsInFile.isNotEmpty()`, and skips the `no clubs` error (~line 68) when `names != null`; each listed club with no players already keeps its generated roster (existing note at ~line 105). `parse` stops reporting `no "teams" or "players"` when a `league` block is present. Template gains `"slot"`, `"stadium"` on its example team and the three round names in its `league` block, plus one `_readme` line: "Files made with the roster editor need Gridiron Dynasty 1.1 or later."
- [ ] **Step 4: Run** `./gradlew :data:test` — Expected: PASS, including `ImportFuzzTest` and `RosterImportTest`.
- [ ] **Step 5: Docs.** SPEC 9.4: `slot`, `stadium`, round names, names-only files (mark the change to the locked section). ROSTERS.md: the new fields. DECISIONS.md ADR: "`slot` pins a club to the slot it replaces; `teams.json` abbreviations are frozen".
- [ ] **Step 6: Commit** `feat: roster files can pin a club's slot, name its stadium and the playoff rounds`.

---

### Task 3: `RosterDraft` — the editor's model

**Files:**
- Create: `data/src/main/kotlin/com/nflsim/data/roster/RosterDraft.kt`
- Test: `data/src/test/kotlin/com/nflsim/data/roster/RosterDraftTest.kt`

**Interfaces:**
- Consumes: `LeagueGenerator.teamSeeds`, `RosterJson.conferenceOf/divisionOf`, `LeagueImport.build`.
- Produces:

```kotlin
data class LeagueFields(val name: String = "", val short: String = "",
    val americanName: String = "", val americanShort: String = "",
    val continentalName: String = "", val continentalShort: String = "",
    val wildCard: String = "", val divisional: String = "",
    val conferenceChampionship: String = "", val championship: String = "")
data class ClubFields(val slot: String, val abbrev: String = "", val city: String = "",
    val nickname: String = "", val stadium: String = "")      // blank = default
data class PlayerFields(val name: String, val position: String,
    val overall: Int? = null, val number: Int? = null, val age: Int? = null)
sealed interface Edit { data class Ok(val draft: RosterDraft) : Edit; data class Refused(val why: String) : Edit }
data class Opened(val draft: RosterDraft?, val notes: List<String>, val errors: List<String>)

class RosterDraft /* wraps an immutable JsonObject */ {
    companion object {
        val slots: List<TeamSeed>                       // teamSeeds order
        fun empty(): RosterDraft
        fun open(text: String): Opened
    }
    val league: LeagueFields
    fun club(slot: String): ClubFields
    fun players(slot: String): List<PlayerFields>
    val changedSlots: Set<String>
    val notShown: List<String>                          // teams/keys kept but not editable
    fun withLeague(f: LeagueFields): RosterDraft
    fun withClub(f: ClubFields): Edit                   // Refused on duplicate abbrev
    fun withPlayer(slot: String, index: Int?, p: PlayerFields): Edit  // null index = add; Refused on bad name/position/range
    fun withoutPlayer(slot: String, index: Int): RosterDraft
    fun toJson(): String                                // pretty, teams shape, `_readme` first
}
```

- [ ] **Step 1: Write the failing tests** in `RosterDraftTest`:
  - `an empty draft writes a file that imports as the default league` — `LeagueImport.build(RosterDraft.empty().withLeague(LeagueFields(name = "Example Football League")).toJson(), 2026, 1L).league!!.names.league == "Example Football League"` and team NYS still "New York".
  - `a renamed club lands in its own slot` — `withClub(ClubFields("BOS", abbrev = "BAY", nickname = "Knights"))` → imported team BAY has city "Boston".
  - `blank reverts to the default` — set nickname "Knights" then "" → `club("BOS").nickname == ""` and `"nickname"` absent from `toJson()`; `"abbrev":"BOS"` still present.
  - `abbreviations are trimmed and uppercased` — `" bay "` → `"BAY"`.
  - `an abbreviation another club uses is refused` — `withClub(ClubFields("NYS", abbrev = "BOS"))` is `Edit.Refused` whose `why` contains "Boston".
  - `out of range numbers are refused` — overall 39, 100; number 100; age 19, 46 → `Refused`; overall 40 and 99 → `Ok`.
  - `fields the editor does not show survive a round trip` — open a file whose player has `"ratings":{"spd":93}` and `"college":"State"`, team has `"staff":{"headCoach":"Chris Sample"}` and an unknown key `"x":1`; edit that player's overall; `toJson()` still contains all four.
  - `a flat players list opens into the teams shape` — `{"players":[{"name":"Sam Example","position":"QB","team":"BOS"},{"name":"Riley Sample","position":"RB"}]}` → `players("BOS").single().name == "Sam Example"`, output has `"teams"`, and the teamless player in top-level `"players"`; `Opened.notes` says the shape changed.
  - `a team with no slot of its own is kept and listed` — two teams both `"abbrev":"NYS"` → second appears in `notShown` and in `toJson()`.
  - `a file that is not JSON opens nothing` — `open("name,position\nA,QB")` → `draft == null`, `errors` non-empty.
- [ ] **Step 2: Run** `./gradlew :data:test --tests '*RosterDraftTest*'` — Expected: FAIL, unresolved `RosterDraft`.
- [ ] **Step 3: Implement** in `RosterDraft.kt`. Teams are keyed by `slot`; a team without `slot` is assigned by abbreviation, else first free slot in its conference + division (the importer's order). Every written team carries `slot`, `abbrev` (slot default when blank), `conference`, `division`. A team with no changes and no players is dropped from output. Player edits touch only `name position overall number age` keys of that player's object.
- [ ] **Step 4: Run** `./gradlew :data:test` — Expected: PASS.
- [ ] **Step 5: Commit** `feat: RosterDraft, a roster file the editor can change a field at a time`.

---

### Task 4: The editor screens

**Files:**
- Create: `app/src/main/java/com/example/nflsimtext/ui/RosterEditorScreen.kt` (league, clubs list, club, player form)
- Create: `app/src/main/java/com/example/nflsimtext/ui/RosterDraftFile.kt` (autosave: `filesDir/roster-draft.json`)
- Modify: `app/src/main/java/com/example/nflsimtext/ui/DynastyApp.kt` (`TitleScreen` ~line 514: **Make a roster file** button; `when` at ~line 178: show `RosterEditorScreen` while `editingRosters` is true; `BackHandler` returns to title)
- Modify: `app/src/main/java/com/example/nflsimtext/ui/DynastyStore.kt` (extract the summary lines in `previewImport` into `fun importSummaryLines(result: LeagueImport.Result): List<String>` for reuse by Check)
- Modify: `docs/SPEC.md` (new §9.4 subsection "Roster editor"; screen table near line 1557), `docs/ROSTERS.md` ("The quick way" leads with the editor), `docs/DECISIONS.md` (ADR "The editor edits the file, not a league")
- Test: `app/src/test/java/com/example/nflsimtext/ui/RosterDraftFileTest.kt`

**Interfaces:**
- Consumes: Task 3's `RosterDraft`, `Edit`, `Opened`, `*Fields`; `Downloads.write`; `LeagueImport.build(text, DynastyStore.YEAR, 1L)`.
- Produces: `object RosterDraftFile { fun load(dir: File): RosterDraft; fun save(dir: File, draft: RosterDraft); fun clear(dir: File) }` (missing or unreadable file → `RosterDraft.empty()`); `@Composable fun RosterEditorScreen(onBack: () -> Unit)`.

- [ ] **Step 1: Write the failing test** `RosterDraftFileTest`: save a draft with a league name and a player into a temp dir, `load` returns equal `league` and `players`; `load` of an empty dir and of a dir holding `"garbage"` returns `RosterDraft.empty()`.
- [ ] **Step 2: Run** `./gradlew :app:testDebugUnitTest --tests '*RosterDraftFileTest*'` — Expected: FAIL.
- [ ] **Step 3: Implement** `RosterDraftFile`, then the screen, following the design's mock: home page (League, Conferences, Playoff rounds, Clubs "N of 32 changed", buttons Check / Save to Downloads / Open a file / Start over), club page (four fields with greyed defaults, players sorted by position, "N listed · M open spots, the game fills these", Add player), player form. Each edit autosaves via `RosterDraftFile.save`. `Edit.Refused.why` shows under the field. Open uses `ActivityResultContracts.OpenDocument` like the title screen; errors keep the current draft, notes are shown. Save writes `gridiron-dynasty-rosters.json` via `Downloads.write` and shows where. Start over asks to confirm. Check runs `LeagueImport.build` off the main thread and lists `importSummaryLines`.
- [ ] **Step 4: Run** `./gradlew :app:testDebugUnitTest` — Expected: PASS.
- [ ] **Step 5: Docs** as listed above.
- [ ] **Step 6: Commit** `feat: make a roster file in the app`.

---

### Task 5: Verify end to end

- [ ] **Step 1: Run** `./gradlew :engine:test :data:test :app:testDebugUnitTest :app:lintDebug` — Expected: all PASS.
- [ ] **Step 2: Run the app** (emulator or phone; back up the phone first per the usual routine). Make a file: name the league, rename the BOS slot's nickname, name its stadium, add one QB, name the Wild Card round. Check shows no errors. Save. Start a new dynasty with **Start with my own rosters** from that file: the hub shows the league name; the BOS slot's club has the new nickname, its home games show the stadium name, the QB is on its roster.
- [ ] **Step 3: Grep** the diff for real names: `git diff main --stat` and a review of new strings — only invented names.
- [ ] **Step 4:** Report results; no `versionCode` bump on this branch.
