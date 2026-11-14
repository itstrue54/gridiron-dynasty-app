# Roster editor — design

Date: 2026-11-14. Status: draft for approval. Target: the first update after the
Google Play launch (versionCode after 3).

## Intent

Real-player rosters reach Gridiron Dynasty only through files players make and
share themselves (SPEC 9.4: nothing real ships with, is bundled in, or is
downloaded by the app). Today a roster maker hand-edits
`gridiron-dynasty-rosters.json` in a text editor. The editor makes building that
file as easy as possible, on the phone, inside the app, so the community that
makes roster files can exist at all.

It names the whole league — league, conferences, clubs, playoff rounds,
stadiums — and fills rosters.

## Goals

- A **Make a roster file** entry on the title screen, usable without a dynasty.
- Everything the maker sets is an addition. **Anything left alone stays the
  game's default**, and the saved file holds only what was changed.
- Editable:
  - league: name, short name;
  - conferences (American, Continental): name, short name;
  - playoff rounds: Wild Card, Divisional, Conference Championship, and the
    title game (`championship`, which exists today);
  - each of the 32 club slots: abbreviation, city, nickname, stadium name;
  - each club's players: name, position, overall, number, age (fidelity level
    "B" of SPEC 9.4).
- Defaults are shown greyed next to each field. Club and stadium defaults are
  real (they come from `teams.json`, fixed across dynasties); players and
  coaches show as "N open spots — the game fills these".
- Work is kept as a draft on the phone as the maker goes, and survives the app
  closing.
- **Save** writes JSON to Downloads via the existing `Downloads.write`.
- **Check** runs the draft through the real importer (`LeagueImport`) and shows
  the `ImportReport`, so the maker sees what players will see.
- **Open** an existing roster file to keep editing it. Fields the editor does
  not show (exact `ratings`, `staff`, `gm`, schemes, injuries, `college`,
  height/weight, unknown keys) are **kept untouched** through a round trip.

## Non-goals

- Editing coaches, GMs or schemes (the format supports them; the editor
  preserves them but does not edit them).
- Exact per-rating entry (fidelity "C"). Hand-added ratings survive a round trip.
- Moving clubs between conferences or divisions. 32 fixed slots.
- Stadium dome / altitude / capacity / crowd noise / climate. Name only; the
  rest keeps the slot's default.
- CSV output. JSON only.
- Any sharing, upload, or download feature.

## Anti-goals

- **The app must never contain, suggest, fetch, or link to real player data.**
  No "import from URL", no example with real names, nothing in the Play listing.
  The editor is a blank tool.
- A file the editor writes must never import differently from what the editor
  showed (wrong slot, lost field).
- No change to how existing hand-made files import.

## Constraints

- AGENTS.md: `:engine` stays pure Kotlin; dependency direction `app → data →
  engine`; engine changes need unit tests; SPEC.md updated in the same change;
  save-format change needs a version bump and a migration in `data/migration/`.
- Launch-update risk: keep engine changes minimal.

## Approaches considered

1. **Edit the file itself (chosen).** The editor works on a draft of the roster
   JSON document, shows defaults beside fields, saves JSON, and validates by
   running the real importer. Keeps "only what you changed" true by
   construction and reuses import code. Trade-off: the maker never sees
   generated players, only open spots.
2. Edit a generated league, export the difference. Nicer to browse, but the
   generated players shown aren't the ones anyone else gets, and diff export
   is error-prone. Rejected for launch risk.
3. Separate web tool. Not part of a Play update. Rejected.

## How it works (decided)

### Format additions (data module)

1. **`slot` on a team** — the default abbreviation of the slot it replaces
   (e.g. `"slot": "NYS"`). Needed because `LeagueImport.placeClubs` today
   places a club whose abbreviation is new into the *first free* slot of its
   division in `base.teams` order, so renaming the second club of a division
   would land on the first. With `slot`, placement tries that slot first, then
   falls back to today's rules. Files without `slot` import exactly as before.
   The editor always writes `slot` for every club it lists, plus that slot's
   conference and division.
2. **`stadium` on a team** — a name string (an object `{ "name": … }` is also
   accepted). `LeagueImport` copies the name onto the slot's generated
   `Stadium`, keeping every other stadium field.
3. **Playoff round names in the `league` block** — `wildCard`, `divisional`,
   `conferenceChampionship` (alongside existing `championship`).
4. **A file that names things but lists no players imports.** Today
   `LeagueImport.build` rejects a file with fewer than one player ("no players
   in the file"). It will accept one that names anything (a `league` block, or
   a team with a changed abbreviation, city, nickname or stadium) and lay those
   names over the generated league; a file that names nothing and lists nobody
   is still an error. This changes SPEC 9.4 (LOCKED): only files that fail
   today import differently.

Slot identity: `slot` is the default abbreviation from `teams.json`. Those 32
abbreviations become a fixed contract (ADR): renaming one breaks shared files.

Files that predate the update: older importers ignore `slot`, `stadium` and
round names, so a renamed club can land in a different slot of its division,
and a names-only file fails. Accepted: the editor ships with the update that
reads them. The file's `_readme` says which version is needed.

### Engine / save

- `LeagueNames` gains `wildCard`, `divisional`, `conferenceChampionship`
  (default blank = the game's current wording).
- Every place that names a round reads them: `SeasonSimulator`'s round titles
  (currently lines ~263-266), `SeasonExporter`, and any app screen that prints a
  round. Blank keeps today's text exactly. A conference championship name may
  contain `{conference}` — **builder's call** whether to support that or simply
  use the name as given for both conferences.
- Save version 68 → 69, a documented no-op migration (old saves read the new
  fields as blank), per SPEC 9.1. A test loads a v68 save.

### Editor model (data module, pure Kotlin, unit-tested)

- `RosterDraft`: the parsed document kept as a `JsonObject`, plus typed
  accessors for the fields the editor edits. Setting a field to blank
  **removes** the key (so it reverts to default). Unknown keys and unedited
  fields are never touched.
- `RosterDraft.toJson()` writes pretty JSON, with a short `_readme` noting the
  file is the maker's own data and how to load it. A club with no changes and
  no players is omitted.
- `RosterDraft.from(text)` opens any roster file the importer accepts as JSON.
  A team without `slot` is matched to a slot by abbreviation, else by
  conference + division, the way the importer would; anything it can't place
  is kept and listed as "not shown in the editor".
- Shape: the editor always writes the `teams` shape. Opening a flat `players`
  list or a bare array moves each player with a `team` under that club's slot;
  players with no team stay in a top-level `players` list (free agents, kept
  but not edited). The editor says so on open. "Kept untouched" is about
  fields, not the file's shape.
- `abbrev` is always written: blank reverts to the slot's default
  abbreviation, never removes the key. The editor refuses an abbreviation that
  another slot currently uses (default or changed), saying which club has it,
  so the importer never has to rename a fictional club with an X.
- Defaults come from `LeagueGenerator.teamSeeds`.

### Screens (app module, Compose, existing NdTheme components)

```
Make a roster file
  League            Example Football League   (default: unnamed)
  Conferences       2 named
  Playoff rounds    default
  Clubs             3 of 32 changed
  [Check]  [Save to Downloads]  [Open a file]  [Start over]

Club: slot NYS · American East
  Abbreviation  [ NYK ]   default NYS
  City          [      ]  default New York
  Nickname      [ Knights ]  default Sentinels
  Stadium       [      ]  default Harbor Field
  Players  12 listed · 41 open spots, the game fills these
    QB  #12  Sam Example  27  84      >
    [+ Add player]
```

- Add/edit player: name and position required (position picker of the 17
  game positions); overall 40-99, number 0-99, age 20-45 optional.
- Clubs list shows which slots are changed. Players list sorted by position.
- Draft autosaves to app-private storage (one draft; "Start over" clears it
  after a confirmation).
- Save names the file `gridiron-dynasty-rosters.json` (Downloads adds a
  suffix on collision) and reports where it went.
- Check shows the `ImportReport` with the same component the import preview
  uses.

### Docs

- SPEC 9.4: `slot`, `stadium`, round names; new "Roster editor" subsection.
- `docs/ROSTERS.md`: editor as the quick way; new fields.
- `RosterJson.template()`: shows `slot`, `stadium`, round names.
- DECISIONS.md: ADR "The editor edits the file, not a league" and "`slot`
  pins a club to the slot it replaces".

## Left to the builder

- Compose layout details and navigation within `DynastyApp`.
- Where the draft file lives in app storage.
- Exact validation messages.
- The `{conference}` question above.

## Calls made during review (check these)

- Names-only files import (format addition 4) — changes locked SPEC 9.4.
- `slot` = default abbreviation; `teams.json` abbreviations frozen.
- Files are for the updated app; no attempt to make old builds place them right.
- Opened flat/array files are rewritten in the `teams` shape.
- An abbreviation already used by another slot is refused.

## Release

- Feature branch `roster-editor` from `main`; versionCode bump (to 4 or
  whatever follows the launch build) is a separate `chore:` commit at release.
- Calibration bands (SPEC 13.2) are not affected: no sim behavior changes.
