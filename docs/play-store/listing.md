# Store listing

## Title (30 characters max)

Fourth & Forever: Football Sim

"Football GM" is another game's name, and Play treats a title that borrows
one as keyword spam; "Football Sim" says what this is in words nobody owns.

## Short description (80 characters max)

American football GM sim: draft, trade, call plays. Build a dynasty offline.

## Full description (4,000 characters max)

Play Console shows this as plain text, so the headings are capitals, not
Markdown: copy everything between the two lines.

---

Be the general manager and head coach of a pro American football club, and build a dynasty that lasts for decades. Draft the players, sign them, trade for them, and call the plays when it matters - or let your coordinators run the game while you run the franchise.

Fourth & Forever is a deep football sim you play offline: thirty-two fictional clubs and seventeen hundred players you will come to know. Rookies you drafted, veterans you kept, and the ones that got away.

BUILD THE ROSTER
• Scout the draft through your own scouts. You never see a player's true ratings, only what your people believe - and a range narrows as you get to know him.
• Run your own draft room. Clubs call with offers for your players, and you can deal picks and players before the first pick.
• Trade with any club before the trade deadline. Rival general managers answer in their own words, call you with offers, and come knocking for anyone you put on the trade block.
• Re-sign your stars, use the franchise tag, and bid in free agency under a real salary cap. Cut a bad contract and you still pay for it.

COACH THE TEAM
• Hire and fire your coaches and general manager each spring, from the men out of work and new candidates. Promote another club's coordinator to head coach: his club can't stop you, and yours can't stop them. A new coordinator brings his own scheme and tendencies.
• Set your depth chart and a game plan: how often you pass, when you blitz, how often you go for it on fourth down.
• Watch every game play by play, call the plays yourself, or sim straight to the final score.
• Want to play commissioner? Turn on player editing and rewrite any player's position, ratings and traits. Or leave it off and play it straight.

LIVE WITH THE CONSEQUENCES
• Agents haggle over every contract. Underpaid stars hold out of camp. Fans want the rookie quarterback when the veteran struggles.
• Rival clubs make deadline deals, and players ask out of losing teams.
• Every career is kept season by season: champions, awards, league leaders, league records and a hall of fame.

A FOOTBALL SIMULATION BUILT TO FEEL REAL
Calibrated against real pro football statistics - how often teams run and pass, how many points they score, how often the ball comes loose - with fatigue, injuries and weather. Play it Realistic, Arcade or Grinder, or tune every value yourself.

BUY ONCE, PLAY OFFLINE
Buy it once and it is yours: no ads, no in-app purchases, no accounts, and no internet connection needed. A football management game for long seasons wherever you are.

---

## Keywords

Chosen in December 2026 from the titles and descriptions of the other
American football management games (Pocket GM, Football Legacy Manager,
Ultimate Pro Football GM, Football Coach, Sports Dynasty), not from
search-volume data. Measure them once the app is live: Play Console ->
Grow users -> Store performance shows the search terms people found it by.

| Keyword | Where | Why |
|---|---|---|
| American football | short, full (opening line) | "football" alone is soccer to most of the world; Play's results for "football manager" are soccer games |
| football sim / simulation | title, full | what this genre calls itself |
| GM / general manager | short, full | the role the player takes, and the genre's other name |
| head coach, coach | full | the other way people search for this game |
| dynasty, franchise | title, short, full | the long-career promise; "franchise" is also the tag and the mode |
| draft, trade, free agency, salary cap | short, full | the features people look for by name |
| call plays, play calling | short, full | sets it apart from a pure GM game |
| offline, no ads | short, full | searched terms, and both true |
| gridiron | title | the game's name and a word for American football |

Rules for changing them:
- **Never** "Football GM", "Football Manager", "Madden", "NFL" or "Super Bowl":
  other games' names and the league's marks. Play treats them as keyword
  spam or a trademark claim. "Football management game" is the generic phrase.
- No "best", "top", "#1", "new", "free" or a price in the title, icon or
  short description (Play's metadata policy).
- Name each keyword where it is true, a few times at most. Play reads the
  title and both descriptions together; repetition reads as spam to it and
  to people.
- The first two sentences are all most people see before "More": they carry
  American football, general manager, head coach, sim and offline.

## Price

Paid, one time: **$2.99 for the first two weeks, then $4.99** (see
`RELEASE.md`, *Pricing*). The price is set in Play Console, never in the
listing: a price in the text goes stale the day it changes, and Play does not
allow one in the title.

## Category

Games -> Sports

## The name

The app is **Fourth & Forever** on the device. It was called Gridiron Dynasty
until December 2026, when it was renamed because other football games
(on Steam, WhatIfSports and the App Store) already use that name. Its package
name is `io.github.itstrue54.gridirondynasty`, which is permanent once
published and never shown to players, so it keeps the old name.
Neither uses the league's trademarked name, which Play will not accept in an app's
title, icon or description. The source repository keeps its old name; that is
never shown in the store.

## Screenshots

`assets/screenshots/` holds eight phone screenshots. **Upload the `promo-` files**, in their numbered order (see *Captioned screenshots* below); the plain files are their source.

The plain screens: They were taken on a Galaxy S24 Ultra (1080x2340, default display and font size) on 3 December 2026, from the build at `3d1e80ac`, in one fictional dynasty - the Cleveland Forge throughout.

| File | Screen |
|---|---|
| 1-touchdown | a called game: the scoreboard, the Last play box with the goal-line touchdown, both clubs' calls, the kickoff after it, and the field's possession banner |
| 2-call-the-play | calling a play: the coordinator's suggestion, or a formation and then a run or pass |
| 3-draft-report | the draft room's scouting report on a receiver: build, school, his read in the user's scheme, his six key ratings as the scouts' ranges, and the Draft button |
| 4-training-camp | what camp showed, group by group: each group's most improved man, its size and its average change |
| 5-trade-call | another club's general manager calling about the Forge's running back, offering a defensive tackle and a second-round pick |
| 6-hub | the club at 10-1, a contract demand waiting for an answer, a front-office note and the season calendar |
| 7-player-card | another club's defensive tackle: an estimated overall, the ratings his position asks for as ranges, and what a range means |
| 8-game-recap | a 41-35 comeback from 11 down, told by the plays that swung it |

There are two versions of each:
- **The plain file** is the phone's screen with the status bar and the navigation bar cropped off: 1080x2108. The status bar carries the owner's notifications, and neither bar is part of the app.
- **The `store-` version** is the same image scaled onto 1080x1920 in the app's own background colour, because Play asks for 16:9 or 9:16.

- **The `promo-` version** is the plain screen in a phone frame on the title screen's night stadium, under a headline naming the feature. These are the ones to upload.

Play needs at least two; all eight are worth uploading. Nothing in them is a mock-up: every number was played, and the frames never edit the screen inside them.

### Captioned screenshots

`assets/draw-screenshots.py` builds them (`python3 draw-screenshots.py` from `assets/`): 1080x1920, 24-bit PNG, in the app's own type (Big Shoulders Display, IBM Plex Sans) and colours. The order leads with what the game is about - the draft, trades, calling the plays - because the first three are all most people see before scrolling.

| # | File | Headline | Line |
|---|---|---|---|
| 1 | promo-1-draft-report | Draft your future stars | Your scouts give you ranges, not answers. |
| 2 | promo-2-trade-call | Work the phones | Rival GMs call with offers. Take it, counter, or hang up. |
| 3 | promo-3-call-the-play | Call every play | Pick the formation and the play, or trust your coordinator. |
| 4 | promo-4-touchdown | Win it on the field | Every snap told the way it happened. |
| 5 | promo-5-hub | Run the whole club | Every contract, injury and deadline lands on your desk. |
| 6 | promo-6-player-card | Know your players | Ratings as your scouts see them, and how sure they are. |
| 7 | promo-7-training-camp | Build it in camp | Young players grow, veterans fade, and the cuts are yours. |
| 8 | promo-8-game-recap | Write your legacy | No ads. No accounts. Plays offline. |

Captions follow the listing's rules (*Keywords*): nothing another game or the league owns, no "best" or "#1", and no price. Each one says only what its screen shows.

**When to retake:** after any change to a screen they show. Take them from a fictional club, never from a save loaded from a real-roster file: Play will not accept real league club or player names.
