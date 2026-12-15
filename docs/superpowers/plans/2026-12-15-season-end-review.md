# Season-End Roster Review Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every AI club reviews everyone under contract at season end and keeps, releases or shops each man by need, want and whether it can afford to move on; the user's club gets the same review as advice only.

**Architecture:** A pure `RosterReview` object in `:engine/offseason` judges one club's roster and returns a verdict per man. A new offseason step replaces `stepPruneBadValue`: it shops the SHOP verdicts to other AI clubs through `TradeDesk`'s existing valuation, then releases the RELEASE verdicts (and any shopped man nobody took who also passes the release test). The user's club is skipped by the step and gets `ContractsPause.advice`, shown on the contracts screen.

**Tech Stack:** Kotlin/JVM engine, kotlinx.serialization (Cbor saves), Jetpack Compose app, Gradle.

**Spec:** `docs/superpowers/specs/2026-12-14-season-end-review-design.md`

## Global Constraints

- `:engine` stays pure Kotlin; all randomness from the injected `Rng` (the review itself needs none).
- Every threshold and weight is a field of a new `TuningTable.Review` group (`TuningTable.review`), listed by `TuningFields` (the tuning screen); no magic numbers in the review.
- Money is in thousands, as everywhere in the engine.
- AI clubs only act; the user's club is never released from or traded by the review. Cap compliance (`CapManagement.enforce`) is unchanged and still has the last word, user's club included.
- A save-format change (the `Release.reason` field, the new tuning group) needs `CURRENT_SAVE_VERSION` 71 and a migration step in `data/migration/` in the same change (SPEC 9.1).
- Ratings reach the UI only through `ScoutingLens`: the advice card shows words and money, never a rating.
- SPEC §13.2 bands, the season-shape bands (SeasonShapeTest) and the long-dynasty shape (CALIBRATION Pass 29) stay in range; any band that moves is named in the commit body.
- Update `docs/SPEC.md` (§7 phase 4, §8) and add an ADR in `docs/DECISIONS.md`.
- Commits: `feat:`/`fix:`/`test:`/`docs:`/`tune:`/`refactor:`/`chore:`, footer `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. A position group at or below its required starters (a club with one QB, a lone kicker) - expected: nobody released or shopped from it, whatever his contract.
2. A man whose release costs more in dead money this year than it saves - expected: never released for value; kept or shopped.
3. A shopped man no club wants, or a buyer without cap room or roster space - expected: no trade; he falls back to the release test, else is kept; the buyer never goes over the cap or the 90-man limit.
4. The user's club during an AI-only step - expected: its roster is untouched by the review; it gets advice only, and that advice matches what the same rules would have done to an AI club.
5. A second consecutive offseason on a club already reviewed - expected: no runaway churn; release and shop counts per club stay within the caps.

Each has a test in the owning task (Tasks 2, 3, 4, 5).

---

### Task 1: Measure the offseason before anything changes

**Files:**
- Modify: `engine-cli/src/main/kotlin/com/nflsim/cli/Main.kt` (new `offcal` command)
- Modify: `docs/CALIBRATION.md` (Pass 32 baseline)

**Interfaces:**
- Produces: `offcal [--leagues=N] [--years=M] [--seed=S]` printing, averaged over leagues and years: value releases per club, cap casualties per club, offseason trades (star trades + any shop trades), free-agent signings per club, rostered mean age, rostered mean overall, spread of club talent (top 22), spread of wins, wins carried over (year-on-year correlation).

- [ ] **Step 1: Implement `offcal`** by running `DynastyEngine.advance` through seasons as `dynasty` does and reading each `Dynasty.lastOffseason` report. Defaults `--leagues=4 --years=6 --seed=41`.
- [ ] **Step 2: Run it.** Run: `./gradlew :engine-cli:run --args="offcal --leagues=10 --years=10 --seed=41"`. Expected: completes; every figure printed.
- [ ] **Step 3: Record the baseline** as CALIBRATION "Pass 32 - December 2026 (offseason baseline before the season-end review)", the command and every figure.
- [ ] **Step 4: Commit** `test: offseason calibration tool and the Pass 32 baseline`.

### Task 2: The review itself

**Files:**
- Create: `engine/src/main/kotlin/com/nflsim/engine/offseason/RosterReview.kt`
- Modify: `engine/src/main/kotlin/com/nflsim/engine/tuning/TuningTable.kt` (group `Review`, field `review`), and `TuningFields` if it needs the group registered
- Test: `engine/src/test/kotlin/com/nflsim/engine/offseason/RosterReviewTest.kt`

**Interfaces:**
- Produces:
  - `enum class ReviewCall { KEEP, RELEASE, SHOP }`
  - `enum class Role { STARTER, BACKUP, BLOCKED, SURPLUS }`
  - `data class Review(val player: Int, val name: String, val position: Position, val role: Role, val call: ReviewCall, val reasons: List<String>, val capHit: Int, val worth: Int, val saving: Int, val deadMoney: Int)`
  - `object RosterReview { fun review(club: Team, roster: List<Player>, year: Int, scheme: (Position) -> Scheme, worth: (Player) -> Int, ai: TuningTable.Ai, t: TuningTable.Review): List<Review> }` - one entry per man under contract for [year], in roster order.

Rules (the builder writes the bodies; these are the decisions):
- **Need.** Rank each position group by `rosterValue(p, scheme, year, club.gm.winNowVsFuture, ai)`. Index < `TeamNeeds.requiredStarters` → STARTER; index < `TeamNeeds.ROSTER_TEMPLATE[pos]` → BACKUP; beyond → SURPLUS. A STARTER or BACKUP with a man behind him at least `t.youngerBy` years younger and within `t.behindWithin` roster value → BLOCKED.
- **Want.** `worth` is `Pricer.annual` (it already folds in last season's production, scheme overall and age). Overpaid = `capHit > worth * club.gm.patience`.
- **Afford.** `saving = capHit - deadCap(year).thisYear`; `deadMoney = deadCap(year).total`.
- **RELEASE** when either: (a) the old value cut - overpaid, `capHit > ai.capBigDeal`, `saving > ai.capMeaningfulSaving`, and his group has more men than its required starters; or (b) BLOCKED or SURPLUS, `capHit > worth`, and `deadCap(year).thisYear <= saving * t.deadShare`.
- **SHOP** when BLOCKED or SURPLUS, not released, and `worth - capHit >= t.shopSurplus` (worth more than he costs, so another club may pay for him).
- Never RELEASE or SHOP a man whose group would fall below its required starters; at most `t.maxReleases` RELEASE (largest `capHit - worth` first) and `t.maxShopped` SHOP per club (largest `worth - capHit` first); the rest are KEEP.
- `reasons` are short plain words from fixed templates in `narrative` JSON (`review.*` keys): e.g. "surplus at WR", "a younger man as good behind him", "paid well over his worth", "saves $3.1M". No ratings.

`TuningTable.Review` starting values: `youngerBy = 2`, `behindWithin = 2f`, `deadShare = 0.5f`, `shopSurplus = 500`, `maxReleases = 4`, `maxShopped = 2`.

- [ ] **Step 1: Write the failing tests** in `RosterReviewTest` (fixtures built from `LeagueGenerator.generate(2026, 9L)` rosters with contracts set by `copy`):
  - `a surplus man paid over his worth is released`
  - `a starter is never released for being blocked, and a group at its required starters loses nobody` (Review Focus 1)
  - `a man whose release costs more in dead money than it saves is not released` (Review Focus 2)
  - `an overpaid big deal with depth behind him is released, as the old value cut did`
  - `a blocked man worth more than he costs is shopped, not released`
  - `a younger man as good behind a backup makes him blocked`
  - `no club releases more than maxReleases or shops more than maxShopped`
  - `every reason is words, never a number from a rating` (no digits except money)
  - `the review is the same every time for the same roster`
- [ ] **Step 2: Run them.** Run: `./gradlew :engine:test --tests '*RosterReviewTest'`. Expected: FAIL (RosterReview does not exist).
- [ ] **Step 3: Implement** `RosterReview`, `TuningTable.Review` and the `review.*` lines (each key 8-15 variants if PlayLinesTest-style checks apply to the file used).
- [ ] **Step 4: Run them.** Same command. Expected: PASS. Also `--tests '*TuningTableTest'`: PASS (the group is listed, set and reset).
- [ ] **Step 5: Commit** `feat: a club's season-end review of everyone under contract`.

### Task 3: AI clubs act on it; the old value cut goes

**Files:**
- Modify: `engine/src/main/kotlin/com/nflsim/engine/offseason/OffseasonEngine.kt` (`stepPruneBadValue` → `stepSeasonReview`)
- Modify: `engine/src/main/kotlin/com/nflsim/engine/offseason/CapManagement.kt` (`Release.reason: String = ""`; remove `pruneBadValue` once nothing calls it)
- Modify: `data/src/main/kotlin/com/nflsim/data/SaveFormat.kt` (71), `data/src/main/kotlin/com/nflsim/data/migration/Migrations.kt` (step 70, no-op: the new field and group default)
- Test: `engine/src/test/kotlin/com/nflsim/engine/offseason/SeasonReviewStepTest.kt`, `data/src/test/.../SaveMigrationTest.kt`

**Interfaces:**
- Consumes: `RosterReview.review` (Task 2).
- Produces: `OffseasonState.reviews: Map<Int, List<Review>>` keyed by team id (every club, the user's included, for Task 5); RELEASE verdicts of AI clubs applied as today's value cuts (player to free agent, dead money booked, a `Release` with `reason` = the first reason) into `state.valueCuts`.

- [ ] **Step 1: Write the failing tests:**
  - `the user's club loses nobody to the review` (Review Focus 4) - run the offseason to the contracts pause; the user's roster after the step equals before it, less only cap compliance.
  - `an AI club's released men are free agents with their dead money booked`
  - `a club reviewed twice in a row stays within its caps` (Review Focus 5) - two offseasons, release counts per club ≤ `maxReleases` each year.
  - `the reviews of every club are kept for the contracts pause`
  - SaveMigrationTest: `a version 70 save loads at 71 with its releases unreasoned and the review group at defaults`.
- [ ] **Step 2: Run them.** Run: `./gradlew :engine:test --tests '*SeasonReviewStepTest' :data:test --tests '*SaveMigrationTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** `stepSeasonReview` in place of `stepPruneBadValue` (same slot: after contender trades, before fifth-year options), skipping `ctx.dynasty.userTeamId`; bump the save; add migration step 70.
- [ ] **Step 4: Run them.** Same command. Expected: PASS. Then `./gradlew :engine:test` in the background; any failing test that pinned the old value cut is reported, not edited (AGENTS 11) - a test that asserted `pruneBadValue`'s exact rule is rewritten only if Task 2's rule (a) covers the same behaviour, and that is ledgered.
- [ ] **Step 5: Commit** `feat: AI clubs act on their season-end review; it replaces the value cut` (body: save 71).

### Task 4: The trade block

**Files:**
- Create: `engine/src/main/kotlin/com/nflsim/engine/offseason/TradeBlock.kt`
- Modify: `OffseasonEngine.kt` (`stepSeasonReview` shops before it releases)
- Test: `engine/src/test/kotlin/com/nflsim/engine/offseason/TradeBlockTest.kt`

**Interfaces:**
- Consumes: Task 3's reviews; `TradeDesk.Book`, `TradeDesk.evaluate`, `TradeDesk.make`, `TradeDesk.value`.
- Produces: `object TradeBlock { fun shop(book: TradeDesk.Book, shopped: List<Pair<TeamId, Int>>, except: TeamId, t: TuningTable.Review): Result }` with `data class Result(val book: TradeDesk.Book, val moves: List<TradeMove>, val pickTrades: List<PickTrade>, val unsold: List<Pair<TeamId, Int>>)`.

Rules: for each shopped man (seller order: clubs by team id; men in the review's order), offer him to every other AI club for each of its picks in the coming draft from the latest round up, and take the first deal that the buyer accepts by `TradeDesk.evaluate` (buyer as partner) and that the seller values at least at `TradeDesk.value(book, player, seller)`. One deal per shopped man; a buyer takes at most `t.maxBought` men a spring (starting value 1). Never the user's club, as seller or buyer. Moves carry `reason = "shopped at the season-end review"`.

- [ ] **Step 1: Write the failing tests:**
  - `a shopped man worth more than he costs goes for a pick to a club that wants him`
  - `nobody buys a man no club values; he comes back unsold` (Review Focus 3)
  - `a buyer without cap room or roster space never takes him` (Review Focus 3)
  - `the user's club never buys or sells on the block`
  - `the cheapest pick the buyer accepts is the one paid` (latest round first)
  - `a shop trade and a review release reach the transactions feed and the offseason report as trades and value cuts do today`
- [ ] **Step 2: Run them.** Run: `./gradlew :engine:test --tests '*TradeBlockTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** `TradeBlock`, `TuningTable.Review.maxBought`, and wire it into `stepSeasonReview`: shop first, then release the RELEASE verdicts and every unsold man whose review would have released him had he not been shopped (re-run the release test, rule (b)), else keep. Trades and pick trades join `state.trades` / `state.pickTrades`.
- [ ] **Step 4: Run them.** Same command, plus `--tests '*SeasonReviewStepTest'`. Expected: PASS.
- [ ] **Step 5: Commit** `feat: a club shops the men it can do without before it cuts them`.

### Task 5: The user's club gets the review as advice

**Files:**
- Modify: `engine/src/main/kotlin/com/nflsim/engine/offseason/ContractsPause.kt` (`val advice: List<Review>`)
- Modify: `app/src/main/java/com/example/nflsimtext/ui/ContractsScreen.kt` (a "Front office review" card)
- Test: `engine/src/test/kotlin/com/nflsim/engine/offseason/SeasonReviewStepTest.kt`, `app/src/test/java/com/example/nflsimtext/ui/ContractsAdviceTest.kt`

**Interfaces:**
- Consumes: `OffseasonState.reviews` (Task 3).
- Produces: `ContractsPause.advice` - the user's club's reviews with call RELEASE or SHOP, in the review's order; `ContractsAdvice.lines(advice: List<Review>): List<String>` (pure, for the card).

The card sits above "Expiring contracts", titled "Front office review": one row per man - name, position, "Release" or "Shop him", and his reasons joined ("surplus at WR; saves $3.1M"). Nothing is done by the card; it is advice. Hidden when the advice is empty. Uses `NdTheme` tokens and existing card components.

- [ ] **Step 1: Write the failing tests:**
  - engine: `the user's club gets the same calls as advice that an AI club would act on` (Review Focus 4: run `RosterReview.review` on the user's roster directly and compare)
  - app: `advice lines name the man, the call and the reasons, never a rating`; `no advice, no card` (lines empty).
- [ ] **Step 2: Run them.** Run: `./gradlew :engine:test --tests '*SeasonReviewStepTest' :app:testDebugUnitTest --tests '*ContractsAdviceTest'`. Expected: FAIL.
- [ ] **Step 3: Implement** `advice`, `ContractsAdvice.lines`, and the card.
- [ ] **Step 4: Run them.** Same command. Expected: PASS; `./gradlew :app:assembleDebug` succeeds.
- [ ] **Step 5: Commit** `feat: your front office's season-end review, as advice`.

### Task 6: Calibrate the league back into shape

**Files:**
- Modify: `engine/src/main/kotlin/com/nflsim/engine/tuning/TuningTable.kt` (Review values only, unless a ruling says otherwise)
- Modify: `docs/CALIBRATION.md` (Pass 33)

- [ ] **Step 1: Measure.** Run: `./gradlew :engine-cli:run --args="offcal --leagues=10 --years=10 --seed=41"`. Compare with Pass 32.
- [ ] **Step 2: Tune `TuningTable.Review`** until: value releases per club land between Pass 32's figure and 2.5 times it; shop trades average 0.5-3 a league each spring; rostered mean age and overall within 0.5 of Pass 32; spread of wins over the last five years within 0.15 of Pass 32; wins carried over within 0.05.
- [ ] **Step 3: Run the season and game gates.** Run: `./gradlew :engine:test --tests '*SeasonShapeTest' --tests '*CalibrationTest' --tests '*SeasonTest' --tests '*DynastyTest*'`. Expected: PASS.
- [ ] **Step 4: Record Pass 33** (command, every figure against Pass 32, the tuned values and why).
- [ ] **Step 5: Commit** `tune: the season-end review's thresholds` (body: every band that moved, or "no band moved").

### Task 7: Spec, decision record, and the phone

**Files:**
- Modify: `docs/SPEC.md` (§7 phase 4, §8: the review, the trade block, the advice card, `TuningTable.review` in §12, save 71)
- Modify: `docs/DECISIONS.md` (ADR: the review replaces the value cut; the user's club advised, never moved)

- [ ] **Step 1: Write SPEC and ADR** from the code as built.
- [ ] **Step 2: Full suite.** Run: `./gradlew :engine:test :data:test :app:testDebugUnitTest :app:assembleDebug`. Expected: all pass.
- [ ] **Step 3: Phone check** on the S24 Ultra (serial R5CXB1GRTDZ, always `adb -s`): fresh backup of the user's saves first; side-by-side `.diagtest` build (temporary `applicationIdSuffix`, restored with `git checkout -- app/build.gradle.kts`); never touch `io.github.itstrue54.gridirondynasty.debug`; guarded driver `~/.cache/gridiron-phone-backup/tools/g.py`. Play a test dynasty to the offseason's contracts step and check the Front office review card. If no phone is attached, stop and ask.
- [ ] **Step 4: Commit** `docs: the season-end review in the spec and the decision record`.

---

## Addendum: the general manager's judgement (spec addendum 2026-12-15)

### Task 8: The judgement rating and its save

**Files:**
- Modify: `engine/.../model/GmProfile.kt` (`val judgement: Float = 0.5f`; `generate` draws it LAST)
- Modify: `data/.../SaveFormat.kt` (72), `data/.../migration/Migrations.kt` (step 71: judgement from `SplitMixRng(league.seed).split("gm-judgement|${team.abbrev}")`, and for `gmPool`), `data/.../roster/StaffJson.kt` (optional `"judgement"`)
- Test: `GmProfileTest` (generate's other four traits unchanged for a fixed seed; judgement in 0..1), migration test (a 71 save gains a deterministic judgement per club and pool GM), StaffJson test (key read; absent → drawn)

- [ ] Step 1: failing tests. Step 2: RED. Step 3: implement. Step 4: GREEN + `:data:test`. Step 5: commit `feat: every general manager has a judgement rating`.

### Task 9: Judgement in the review; cuts at a loss; calibrate

**Files:**
- Modify: `engine/.../offseason/RosterReview.kt` (worth read through the GM: `worth × (1 + e)`, `e ~ N(0, review.misread × (1 − judgement))` clamped to ±2 sd, from `rng.split("review-read|$year|${team}|${player}")`; the rng is a named split, touching no existing stream)
- Modify: `TuningTable.Review` (`misread`; `deadShare` may exceed 1, now guarding rule (a) too)
- Modify: `engine/.../offseason/CampDecisionsTest.kt` (patient vs hasty over eight leagues; user-approved)
- Modify: `docs/CALIBRATION.md` (Pass 34)
- Test: RosterReviewTest — a judgement-1 GM's calls equal the true-worth calls; a judgement-0 GM over many men makes at least one call a sharp one would not; same inputs → same calls; a man whose dead money is under `deadShare × saving` with `deadShare > 1` is released

- [ ] Steps: failing tests, RED, implement, GREEN; offcal 10×10 seed 41 with `--set` sweeps of `review.misread` and `review.deadShare`; target review releases 1.16-2.90 a club and every Pass 32 band held; full `:engine:test`; commit `feat:` for the rule and `tune:` naming every band that moved.

### Task 10: Judgement on screen; docs; phone

**Files:**
- Modify: `app/.../ui/StaffScreen.kt` (GM block line in words: sharp / sound / poor reader of his own roster), `StaffJobScreen.kt` (same line in the GM hiring list)
- Modify: `docs/SPEC.md` (§8.2 GmProfile, §7 review, §12, save 72), `docs/DECISIONS.md` (ADR: GM judgement)
- Test: app unit test on the words helper (three bands, never a number)

- [ ] Steps: failing test, RED, implement, GREEN; docs; full suite `./gradlew :engine:test :data:test :app:testDebugUnitTest :app:assembleDebug`; phone check as Task 7 Step 3 (the staff screen line and the advice card); commit.
