# The season-end roster review - design

Date: 2026-12-14. To be built on its own branch once `qb-reads` is merged.

## Intent

At the end of each season every AI club should look at everyone it has under
contract and decide, the way a front office does, whether it still **needs**
him, whether it still **wants** him, and whether it can **afford to move on**
from him - then keep him, release him, or shop him. Today a club only cuts to
get under the cap and drops a handful of overpaid big deals
(`CapManagement.enforce`, `CapManagement.pruneBadValue`, SPEC 7 phase 4); it
never asks whether a man is surplus, past it, a poor fit, or played badly.

The user asked for this on 2026-12-14 and approved the shape below.

## The review (every AI club, every man under contract)

1. **Need.** Is he a starter, a needed backup, or surplus beyond the roster's
   usual size at his position (`TeamNeeds.ROSTER_TEMPLATE`)? Is a younger man
   as good, or nearly, behind him?
2. **Want.** His value for the money against his cap hit (the existing pricer),
   how well he fits the club's schemes, his age and expected decline, and how
   he actually played this season (his stat line and graded reps where the
   box score keeps them).
3. **Can we afford to move on.** What releasing him saves after dead money this
   year and next (`Contract.deadCap`), and the cap room left once his spot is
   filled at a replacement's price.

Each man gets one decision:
- **Keep.**
- **Release** - when he is neither needed nor wanted and moving on saves money
  that matters, or when he is surplus and cheap to cut. (As built: a surplus
  man paid no more than he is worth is kept at the review and left to the cut
  to 53, which keeps the positional minimums and then the best by value -
  ruled 2026-12-16.)
- **Trade block** - when he still has value to another club but less to this
  one; the existing offseason trade machinery is offered him first, and an
  unmoved man falls back to keep or release by the same tests.

## Constraints

- Runs in the offseason's contract-decisions phase, alongside (and absorbing)
  `pruneBadValue`; cap compliance (`enforce`) still runs and still has the last
  word.
- AI clubs only; the user's club gets the review as advice (a list on his
  contract screen), never an automatic move.
- Every threshold and weight is a `TuningTable` field (AGENTS 4); all draws from
  the injected `Rng`.
- Release notes and trades appear in the existing transactions feed and news.
- Calibrated: roster turnover, free-agent pool size and quality, cap space
  league-wide, and the season bands (§13.2) - especially the wins spread and
  repeat division winners, which turnover drives - stay in range. A soak like
  `docs/CALIBRATION.md` pass 29 confirms a long dynasty doesn't drift.
- Save format: if the review's verdicts are stored (for the user's advice
  list), a save migration in the same change.
- Tests for each rule; `:engine:test` green; SPEC §7/§8 and an ADR updated.

## Approaches

1. **One review pass replacing `pruneBadValue` (chosen).** A single scored
   review per club with need, want and affordability, producing keep / release
   / shop. One place for the judgement; the old value-cut becomes one case of
   it.
2. **Add surplus and decline cuts beside `pruneBadValue`.** Smaller, but two
   passes judging the same players by different rules, and no trade block.
3. **Trade-first market for every surplus man.** Most realistic, but a large new
   market; the existing trade code can carry the block without it.

## Left to the builder

- The scoring formulas and their starting values.
- How "how he played" is read from what the season keeps.
- How many trade-block men a club shops at once, and how the trade code prices
  them.

## Addendum, 2026-12-15: the general manager's judgement

**Why.** As first tuned the review released 0.29 men a club a spring against
the old value cut's 1.16, and every club judged its own men perfectly. The
user chose (a) to let a club cut a man at a loss, and (b) that "GMs should
make good or bad decisions according to their ratings": a new judgement
rating, not the club's scouting eye.

**What.**
- `GmProfile.judgement`, 0..1, drawn after the existing traits so their
  values do not move; set at league build and for new GMs in the pool, carried
  when a GM changes clubs. Old saves: save 72, migration step 71 assigns one
  from the league seed and the club. Roster files may give `"judgement"`.
- At the season-end review a GM reads each man's worth with an error whose
  spread shrinks as judgement rises: near-true for a sharp GM, about 30% either
  way for a poor one. The error is fixed per (club, man, year) through a named
  `Rng.split`, so a save replays the same. The misread worth drives every
  review call (release, shop, keep); buyers on the block still value a man by
  the trade desk's own rules.
- The dead-money limit (`review.deadShare`) may exceed 1, so a club cuts a man
  at a loss; it applies to the big-deal rule as well.
- Calibration target: review releases within the old value cut's 1.16-2.90 a
  club, every other Pass 32 band held.
- The user's front-office card shows his own GM's read: a poor GM gives poor
  advice. The staff screen and the GM hiring list describe judgement in words,
  never a number.
- CampDecisionsTest's patient-versus-hasty check counts eight leagues, not two
  (user's approval, 2026-12-15).

**Non-goals.** Judgement does not yet touch free agency, trades or "Let the
front office decide".
