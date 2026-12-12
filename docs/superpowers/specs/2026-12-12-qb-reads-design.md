# Reads at the line and after the snap - design

Date: 2026-12-12. Branch: `qb-reads`.

## Intent

Make quarterbacks and defences play as smart, or as dumb, as their ratings say.
Today a pass is one throw to one named receiver, open or not, and nobody adjusts
before the snap. After this change:

- the quarterback reads the defence at the line and can change the call;
- the defence disguises what it is doing and adjusts too;
- after the snap the quarterback works through up to four reads, and gets
  further, faster and more accurately the better he is;
- the play's text tells it one stage at a time, revealed in beats.

A veteran passer and a rookie should feel different within a few snaps, and so
should a disciplined secondary and a careless one.

## Decisions the user made

- **Everyone gets it.** Every snap in the league - the CPU coordinators' and the
  user's - goes through the same pre-snap and progression logic.
- **Revealed in beats (option A).** When the user calls a snap, or steps through
  a game with Next play, the stages appear one after another with a short pause:
  the pre-snap read, the snap, read 1, read 2..., then the result. The
  play-by-play history keeps the result line and folds the stages under it.

## Goals

1. Pre-snap: the quarterback's read of the coverage and the box, rated against
   the defence's disguise, can change the call. The defence can disguise its
   shell, show a blitz and drop out, and check out of a call.
2. Post-snap: a progression of up to four reads, timed against the protection,
   with better quarterbacks reading faster, moving on sooner and misreading less.
3. Ratings that passes ignore today do the work: Play Recognition and
   Awareness (quarterback); Play Recognition, Discipline and coverage ratings
   (defence). The hidden Football IQ is not used on the field: SPEC §4.5 (locked)
   defines it as a growth trait, and it already shapes Awareness and Play
   Recognition. (Builder-check call, 2026-12-12.)
4. The league stays inside every SPEC §13.2 band, and the target spread across
   receivers stays football-shaped.
5. Each snap carries its stages as text, saved with the user's own games.

## Non-goals

- No change to how coordinators choose a play: `PlayCaller` still picks the
  concept, protection, play action and first read. The new logic runs after the
  call is made.
- No new play-by-play for runs beyond a pre-snap stage (a check, a front). The
  run itself resolves as now.
- No change to special teams, kneels or spikes.
- No drawn animation of the progression; the play window only numbers the reads.
- No new ratings. Everything uses ratings and hidden traits that exist.

## Anti-goals (a failure even if it works)

- A league whose completion, interception, sack or yards-per-attempt numbers
  leave their bands, or where WR1 catches everything because reads 2-4 are open
  too often.
- Text that is a wall: a routine completion must not read as six lines of
  commentary. Two or three beats is normal; four or five is a big play.
- A pause the user cannot skip, or a reveal that replays when he scrolls back.
- A misread that the result contradicts: the stages, the call names under the
  result and the result line must tell one consistent story (he read Cover 2,
  it was Cover 3, and that is why the seam was covered).
- Non-determinism: the same seed must play the same game (SPEC §5.11).

## Constraints (AGENTS.md and the SPEC)

- `:engine` stays pure Kotlin; every draw comes from the injected `Rng`.
- Every new coefficient is a named field in `TuningTable` (SPEC §12).
- New text lives in `narrative/plays.json`; read orders, if data, live in a
  JSON resource, not in Kotlin.
- Model classes stay immutable.
- Saving the stages changes `PlayLog`, so the save version goes 69 -> 70 with a
  migration in `data/migration/` (old logs simply have no stages).
- SPEC.md (§5 passing, §5.3 pipeline, §5.4 playbooks, the game center row) and
  DECISIONS.md updated in the same change. §5.3 is [LOCKED] and gains a
  pre-snap stage, so SPEC.md's version goes 1.0 -> 1.1, as its own rule asks.
- Every engine change has a unit test; `./gradlew :engine:test` before any
  proposal. No test is weakened. Tests that pin exact game outcomes for a seed
  will change because the snap draws more numbers; each such change is reported
  with why, never silently re-baselined.
- Calibration: the full `GameCalibration` run, with every band reported in the
  commit message that moves one, and the passes recorded in `docs/CALIBRATION.md`.

## Approaches considered

1. **Pre-snap step plus a read loop inside the pass resolver (chosen).** Keep
   `PassResolution`'s pieces - protection, the matchup, completion,
   interception, the catch - and put a pre-snap stage in front of every snap and
   a loop over reads in the middle of the pass. The existing per-target matchup
   becomes "how open is read k". Smallest change to a calibrated engine; every
   existing coefficient keeps its meaning.
2. **A tick-based snap clock.** Simulate the snap in tenths of a second, routes
   and rushers moving. Most realistic, but it replaces the calibrated resolver
   wholesale and is far more than the request needs.
3. **Re-target after the fact.** Keep one throw, but let a roll move it from the
   called target to another man. Cheapest, but there is no progression to tell,
   and the text would be invented after the result.

Approach 1 was laid out with the user in conversation and they asked to build
it.

## The design

### The pre-snap stage (every snap)

1. **The defence shows a look.** It shows its real shell or a disguise. The
   chance to disguise, and how good the disguise is, come from the secondary's
   Discipline and Play Recognition and the scheme. Three disguises: a rotation
   (shows two deep, plays one, or the reverse), a sim (shows a blitz, drops
   out), and a creeper (shows coverage, sends one). Shown and real calls are
   both kept.
2. **The quarterback reads it.** His read - quarterback Play Recognition
   and Awareness against the disguise - lands on the real coverage
   and box, or on the shown look (a misread). An undisguised look is read right
   almost always.
3. **The offence may check.** What he can change is capped by trust: a rookie
   (or low Awareness) gets one kind of check, a veteran the menu. Checks:
   - run, when he reads a light box against a pass call;
   - pass, when he reads a stacked box against a run call;
   - keep a back or tight end in, when he reads pressure;
   - hot route the first read to a quick concept, against press or zero cover;
   - flip the first read to the other side, away from a bracket.
   A check made on a misread is a check into the wrong thing, and plays so.
4. **The defence may check back.** Against an empty backfield a blitz becomes
   coverage; against heavy personnel the box adds a man. Rated on the defence's
   Play Recognition.

Pre-snap penalties keep their current place (before anything moves).

### The progression (passes)

1. **The read order.** The call's first read is the target it names today. Reads
   2-4 come from the concept: each concept lists the complementary routes and
   their depths (a dig's second read is the crosser, its third the curl, the
   checkdown back last). A back or tight end kept in to block is not a read.
2. **The clock.** Protection - computed as now - gives how many reads he gets
   before pressure arrives. Each read costs time; Awareness and Play Recognition
   make reads cheaper. A quick concept is one read and out.
3. **Each read.** The engine computes how open read k is with today's matchup
   (route against coverage, release, bracket, deep help, red-zone squeeze). The
   quarterback sees that plus his error: a misread adds a false cushion, so a
   covered man looks open. He throws if what he sees clears his bar; the bar
   comes from Awareness and the down and distance. Throw outcomes use the true
   openness, through today's completion, interception and catch code.
4. **Locking on.** A quarterback low in Awareness and Play Recognition may never leave
   read 1 and throw it into coverage.
5. **Out of time.** When pressure arrives before he throws, today's pressure path
   takes over - sack, scramble, throwaway, or a throw under duress to the best
   read he has seen - and the checkdown is the last read.
6. **The defence's reads.** An underneath defender high in Play Recognition (a
   robber, a hook linebacker) can jump the throw: openness down, interception up,
   rated against the quarterback's accuracy and the route.

### The text, one stage at a time

Each snap's `PlayLog` gains its stages, oldest first: the pre-snap line(s), the
read lines, and the result line (which stays the log's `text`, so everything
that reads `text` today - crowd, win probability, recaps - is unchanged).

Lines are written from `narrative/plays.json` with new keys for each stage
(reads the look, fooled by the rotation, checks to a run, slides the protection,
read 1 covered, read 2 open, locks on, jumps the route...). A routine snap is
two or three beats; a big play or a turnover can be four or five.

On screen (option A):
- The Last play card on the user's called game and on Game day's Next play
  reveals the stages one at a time, about half a second apart, then the result
  with its usual edge, sound and haptics.
- A tap on the card shows the rest at once. Jumping, scrolling back or opening a
  finished game never replays the reveal.
- The play-by-play list shows the result line; tapping it unfolds the stages.
- The result card's detail adds a short summary: "Read 2 of 3 · saw the
  rotation" or "Fooled by the rotation · forced read 1".

### The user's own calls (builder-check calls, 2026-12-12)

- The user's call sets the first read and the concept, as the play window draws
  it. The play window numbers the reads 1-4 from the same read order the engine
  uses. The window stays pre-snap only: it draws the call, never the snap.
- **Checks are on by default.** His players adjust at the line as CPU players
  do: his quarterback can check out of his call, and his defence can check back
  out of his defensive call (a blitz into coverage against empty).
- **One setting, "Adjust at the line" (on by default), turns both off** - but
  only on snaps he calls himself in a live game. Snaps he leaves to the
  coordinator, and his club's simmed games, always play as the CPU's do, so his
  club never plays a different game from the other 31 when he isn't calling.
  It is an app setting passed to the snap caller, not saved in the dynasty.
- **Disguises always happen,** his own included: they are how his players play,
  not a call he makes. He does not pick a disguise.
- **The draws don't shift.** The pre-snap stage draws from its own split of the
  snap's `Rng`, always taken whether or not a check is allowed, so turning the
  setting off - or returning the coordinator's suggestion every snap - keeps
  `SnapCaller`'s promise that it plays draw for draw as the coordinators would.
- **What the log names.** `offenseCall` is the call that ran (after any check);
  `defenseCall` is the real defence, not the shown look. A check and a misread
  are told in the stages ("checks from Dagger to HB Inside Zone", "reads two
  deep, it rotates to Cover 3"), so the names under the result never contradict
  them.

### Calibration

All new coefficients start where the league is unchanged in expectation, then
are tuned with `GameCalibration` into the §13.2 bands. **Existing `TuningTable`
defaults may be retuned too** (user's decision, 2026-12-12), so the feature
plays at full strength rather than being dialled down to fit. Each changed
default is reported in its `tune:` commit with the bands it moves, and logged in
`docs/CALIBRATION.md`; old saves pick up changed defaults except where the user
overrode a value. The likely movers are
completion %, INT rate, sacks per game, yards per attempt, passing TDs and
third-down conversion; also run/pass attempts, since checks move them.

**Target share (builder-check call).** §13.2 has no band for it, so the
baseline is today's measured share of targets by position (WR1, WR2, WR3, TE,
RB) from a `GameCalibration` run on `main` before the change. After it, each
position's share stays within 3 percentage points of that baseline; a test or
calibration check enforces it. `targetsQuick/Middle/Deep` keep meaning "who the
call names first".

Each pass goes in `docs/CALIBRATION.md`.

## Left to the builder

- Where the read orders live: a `reads.json` resource (preferred, per AGENTS
  rule 8) or derived from concept depth. Either way the app's play window and
  the engine use one source.
- The exact disguise, recognition, trust and bar formulas, as long as they use
  the ratings named here and every coefficient is a `TuningTable` field.
- How the stages are typed in the log: plain strings, or a small kind + text so
  the UI can style a pre-snap line differently. Both are fine if old saves load.
- Whether the "turn off checks" setting lives in the dynasty or the app's
  settings; it must reach the snap caller for the user's snaps only.
- Reveal timing within the app's motion tokens.
