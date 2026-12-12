# Play diagram above the play call — design

## Intent
When the user calls a snap himself in a live game, a window above the play buttons pieces the play
together as he picks it: the formation lines up, then the play draws on top of it. He sees what he is
calling, and can catch a wrong tap, before the ball is snapped.

## Goals
- A drawn diagram (Xs and Os) at the top of the "Your call" card, offence and defence.
- It opens on the coordinator's call. Picking a formation redraws the players; picking a play adds
  routes, the run lane, blocks, blitzes or the coverage shell, plus one line in words.
- Picking a play no longer snaps the ball. A **Run this play** (offence) / **Play this call** (defence)
  button under the window does.

## Non-goals
- No engine, tuning, playbook-JSON or save-format change. The diagram reads the play sheet as it is.
- No exact alignments: the engine stores personnel, not spots. The picture is illustrative, built
  from the personnel group and the formation's name (Shotgun, Pistol, I-Form, Trips, Bunch, ...).
- No animation of the result.

## Anti-goals
- Slowing a hurried coach: "Run the coordinator's call", Spike and Kneel stay one tap.
- A picture that contradicts the call: the highlighted first read must be the receiver the engine
  throws to (`skillPlayers` order: WRs, then TEs, then backs, `target` coerced to the list), and the
  kept-in blockers must number `protect`.

## Approaches
1. **Pure layout function + Compose Canvas (chosen).** `PlayDiagram` in `:app` turns
   (Formation, Play?) into a list of marks in field coordinates; a small Canvas composable draws them.
   The layout is unit-testable without Compose; one drawing routine serves both sides.
2. Pre-drawn vector art per play: ~100 offence plays and ~50 defence calls, each to draw by hand, and
   a new play in a JSON book would have no picture. Rejected.
3. Diagram geometry in JSON resources beside the playbooks: flexible, but route shapes are
   presentation, not scheme data, and it doubles the work for every book. Rejected.

## Design
- **Coordinates:** x across the field (0..1), y in yards from the line of scrimmage (negative =
  backfield, positive = downfield), drawn with the line of scrimmage near the lower third.
- **Offence:** 5 linemen on the line; QB under centre, or at -5 in Shotgun/Empty, -4 in Pistol;
  backs per personnel (I-Form / Power I / Strong I / Pro Set put a fullback in front of the back);
  tight ends on the line beside the tackles (Wing: off the line); receivers split wide, with Trips /
  Bunch / Quads / Twins / Doubles / Spread deciding sides. Run: an arrow for the ball carrier through
  the concept's gap or edge (outside concepts bend to the edge; sneak/keeper is the QB). Pass: each
  receiver runs a route; the targeted man runs the play's concept and is highlighted, the others run
  plain complements; blockers kept in show a block mark; play action draws a fake to the back.
- **Defence:** front per `DefensiveFront` (linemen and linebackers in its shape), secondary per
  coverage (deep safeties per `deepDefenders`, zone circles for zone, man lines to receivers for man),
  extra rushers drawn as blitz arrows, a box add as a safety rolled down, a bracket as two lines on
  the top receiver.
- **Words:** one line, e.g. "Singleback Doubles · Slant-Flat — quick slant, first read WR1".
- **Flow:** formation chip → window redraws; play chip → selected (highlighted chip) and drawn; the
  confirm button sends the same call the chip used to send.
- Works on phones and the wide-window layout (the card is already width-capped).

## Left to the builder
Exact route shapes per concept, spacing, colours from `NdTheme` (pylon for the first read, chalk for
players, chalkDim for the rest), and canvas height (around 180 dp).

## Verification
Unit tests on `PlayDiagram` (counts per personnel, first read matches the engine order, protect count,
rushers, deep safeties); app tests; on-device check on the S24 Ultra with saves backed up and restored;
SPEC §5 user-control paragraph updated.
