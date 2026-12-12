# Reads at the line and after the snap - design

Date: 2026-12-12. Branch: `qb-reads`.

## Intent

Make quarterbacks and defences play as smart, or as dumb, as their ratings say.
Today a pass is one throw to one named receiver, open or not, and nobody adjusts
before the snap. After this change:

- the coordinator gives the quarterback two audibles with every call, and the
  quarterback reads the defence at the line and audibles if he judges he should;
- the defence disguises what it is doing, and its on-field leader (usually a
  linebacker or safety) reads the offence and can switch to one of his two
  alternates too;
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

1. Pre-snap: every call carries two audibles on each side. The quarterback's
   read, rated against the defence's disguise, decides whether he audibles; the
   defensive leader's read, rated against the quarterback, decides whether the
   defence answers. Neither guarantees a good play.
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

- No change to how coordinators choose the called play: `PlayCaller` still
  picks it as now, then also picks two audibles. The new logic runs after the
  calls are made.
- No new play-by-play for runs beyond the pre-snap stage (an audible, the leader's answer). The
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

### The pre-snap stage (every snap, every game in the league)

The user's revision (2026-12-12): each coordinator hands his quarterback - and
each defensive coordinator his defensive leader - **two audibles** with the
call. Everything below applies to all 32 clubs, in every game, played by the
user or not.

1. **The call comes with two audibles.** With every offensive call the
   coordinator picks two alternates from the same formation in his book, each
   meant to beat a look the called play fears: typically one run (for a light
   box or soft shell) and one pass (a quick throw for pressure or a stacked
   box). The defensive coordinator does the same for his call: two alternate
   coverages or pressures from the same front.
2. **The defence shows a look.** It shows its real shell or a disguise. The
   chance to disguise, and how good the disguise is, come from the secondary's
   Discipline and Play Recognition and the scheme. Three disguises: a rotation
   (shows two deep, plays one, or the reverse), a sim (shows a blitz, drops
   out), and a creeper (shows coverage, sends one). Shown and real calls are
   both kept.
3. **The quarterback reads it.** His read - quarterback Play Recognition and
   Awareness against the disguise - lands on the real coverage and box, or on
   the shown look (a misread). An undisguised look is read right almost always.
4. **He audibles if he thinks he should.** He weighs the called play and his
   two audibles against what he believes he sees, and switches when an audible
   looks clearly better. How far "clearly" is, and how good his judgment of
   "better" is, come from his ratings: a sharp veteran audibles when he should
   and stays put when he shouldn't; a raw one audibles at shadows or never.
   He can only audible to one of the two; he cannot invent a play. An audible
   made on a misread is an audible into the wrong play, and plays so.
5. **The defensive leader answers.** Each defence has a leader on the field:
   its linebacker or safety highest in Play Recognition and Awareness (a lineman
   or corner only if no linebacker or safety is on). He reads the offence -
   its formation and any audible, rated against the quarterback's Awareness -
   and may switch to one of his coordinator's two alternates when he reads that
   one as clearly better. A bad read sends the defence into the wrong call. If
   the quarterback audibled, the leader's read comes after it, so a good leader
   can answer an audible and a poor one can't.
6. **The snap plays out.** The final calls resolve through the normal run or
   pass resolution, so an audible is never a guaranteed win: a good audible into
   a good defence, or into a defence whose leader answered it, can still fail.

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
(reads the look, fooled by the rotation, audibles to the run, stays with the
call, the leader answers, read 1 covered, read 2 open, locks on, jumps the
route...). A routine snap is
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

### The user's own calls

- The user's call sets the play and its first read, as the play window draws
  it. The play window numbers the reads 1-4 from the same read order the engine
  uses. The window stays pre-snap only: it draws the call, never the snap.
- **His audibles (proposal).** When he picks a play, his coordinator fills in
  its two audibles, shown under the window ("Audibles: HB Inside Zone, Double
  Slants"); he can tap one to swap it for another play in the same formation.
  On defence, the same for his two alternates. Taking the coordinator's call
  takes his audibles as well.
- **His players audible as anyone's do.** His quarterback can audible out of
  his call and his defensive leader out of his defensive call, judged on their
  ratings exactly as the CPU's are.
- **One setting, "Adjust at the line" (on by default), turns both off** - but
  only on snaps he calls himself in a live game. Snaps he leaves to the
  coordinator, and every simmed game, always play as above, so his club never
  plays a different game from the other 31 when he isn't calling. It is an app
  setting passed to the snap caller, not saved in the dynasty.
- **Disguises always happen,** his own included: they are how his players play,
  not a call he makes. He does not pick a disguise.
- **The draws don't shift.** The pre-snap stage draws from its own split of the
  snap's `Rng`, always taken whether or not an audible is allowed, so turning
  the setting off - or returning the coordinator's suggestion every snap -
  keeps `SnapCaller`'s promise that it plays draw for draw as the coordinators
  would.
- **What the log names.** `offenseCall` and `defenseCall` are the calls that
  ran, after any audible; `defenseCall` is the real defence, not the shown
  look. An audible and a misread are told in the stages ("Reyes sees six in the
  box and audibles to HB Inside Zone", "Banks reads it and slants the front"),
  so the names under the result never contradict them.

### Calibration

All new coefficients start where the league is unchanged in expectation, then
are tuned with `GameCalibration` into the §13.2 bands. **Existing `TuningTable`
defaults may be retuned too** (user's decision, 2026-12-12), so the feature
plays at full strength rather than being dialled down to fit. Each changed
default is reported in its `tune:` commit with the bands it moves, and logged in
`docs/CALIBRATION.md`; old saves pick up changed defaults except where the user
overrode a value. The likely movers are
completion %, INT rate, sacks per game, yards per attempt, passing TDs and
third-down conversion; also run/pass attempts, since audibles move them.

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
- The exact disguise, recognition and audible-judgment formulas, as long as
  they use the ratings named here and every coefficient is a `TuningTable`
  field.
- How the coordinator picks the two audibles (by situation and what the called
  play fears), as long as they come from the same formation or front in his
  book, so each has a playbook name.
- How the stages are typed in the log: plain strings, or a small kind + text so
  the UI can style a pre-snap line differently. Both are fine if old saves load.
- Reveal timing within the app's motion tokens.
