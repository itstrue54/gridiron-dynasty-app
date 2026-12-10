# Bring your own rosters

Fourth & Forever ships with a fictional league. If you want to play with real
players - an official pro football roster, last season's, your fantasy league - you
supply the file yourself. The game never includes or downloads real names or
ratings.

## The quick way

1. On the title screen, tap **Make a roster file**. Name the league, its
   conferences, playoff rounds and clubs, and list players club by club.
   Anything you leave blank keeps the game's default, shown greyed beside it.
   Your draft is kept on the phone as you go.
2. Tap **Check** to see what the game will make of it, then **Save to
   Downloads**. It lands as `fourth-and-forever-rosters.json`.
3. Back on the title screen, tap **Start with my own rosters** and pick your
   file.
4. The club picker shows what was imported. Choose your club and play.

The editor's **Open a file** picks up any roster file - one you made, or one
you wrote by hand - to keep working on it. What it does not show (exact
ratings, coaches, schemes, injuries and the like) stays in the file as it was.

## By hand

For a big file, or one you build from a spreadsheet, start from the template:

1. On the title screen, tap **Save a roster template**. It lands in your
   phone's Downloads as `fourth-and-forever-rosters.json`.
2. Edit it (any text editor, or paste your data in): one entry per club, each
   with its players. Delete the example club.
3. Load it with **Start with my own rosters**, as above.

## The file

```json
{
  "teams": [
    {
      "abbrev": "KC",
      "city": "Kansas City",
      "nickname": "Drovers",
      "conference": "American",
      "division": "West",
      "players": [
        { "name": "First Last", "position": "QB", "number": 15, "age": 29, "overall": 95 },
        { "name": "First Last", "position": "WR", "ratings": { "spd": 94, "cth": 88 } }
      ]
    }
  ]
}
```

- **Teams:** up to 32. `conference` is American or Continental, `division` East, North,
  South or West. Clubs you leave out stay fictional, so one team is fine.
- **Players:** only `name` and `position` are required. Positions: QB RB FB
  WR TE LT LG C RG RT EDGE DT LB CB S K P LS - and DE, OLB, HB, FS, SS and the
  like are understood.
- **How good:** give `overall` (40-99) and a player is built to that level,
  or give `ratings` codes (0-99) for exact numbers: `spd acc str agi awr prc
  thp tas tam tad cth srr mrr drr rls rbk pbk tak pow mcv zcv kpw kac` and
  more. Anything you leave out is filled in sensibly.
- **Optional:** `number`, `age`, `experience` (accrued seasons), `college`,
  `height` ("6-2"), `weight`, `archetype`, `dev`.
- **Injuries:** `status` puts a player on a reserve list: on his club, paid,
  not one of the 53. `IR` (nfl.com's `RES`) is injured reserve, back only
  when his club designates him (8 a season); `RSR` is IR already designated,
  using one of the 8; `PUP` and `NFI` (`RSN`) come back on their own after
  his club's first 4 games, once healed. `Out` or `Doubtful` costs him a game,
  `Questionable` none. `injuryWeeks` says how many games he will miss
  (at least 4 on reserve).
- **Experience** decides who is a practice-squad veteran: more than two
  accrued seasons. Leave it out and it is worked out from age, so give
  squad players an age or an experience.
- **Roster size:** up to 53 per club go on the roster, the next best on the
  practice squad - 16 places, no more than 6 veterans and 3 at a position,
  as pro football counts them; anyone past that is a free agent. List 53 or more and that is the club's real roster: the
  game adds nobody (no fullback if you list none). List fewer and the
  positions you leave short are filled with made-up players so the club
  can take the field.

## The league's names

Name the league, its conferences and its title game with a `league` block at
the top of the file. They replace the game's own names everywhere: division
names, standings, the hub, league history and the season export.

```json
"league": {
  "name": "Example Football League",
  "short": "EFL",
  "championship": "Example Bowl",
  "conferences": {
    "American": { "name": "Eastern Football Conference", "short": "EFC" },
    "Continental": { "name": "Western Football Conference", "short": "WFC" }
  }
}
```

Conferences are keyed American/Continental (or American/Continental), the same as a team's
`conference`. Leave the block out and the league keeps the game's names.

The block can also name the playoff rounds - `wildCard`, `divisional` and
`conferenceChampionship` (which may contain `{conference}`) - next to
`championship`. A name left out keeps the game's wording.

A file may name things and list no players at all: a `league` block alone, or
clubs with only a name or stadium, is a valid file, and the clubs you leave
without players keep the game's own. Players you do list still need clubs: a
`players` list with no `team` on anyone is refused, `league` block or not.

## Slot and stadium

A club takes the place of a generated club. Give `slot` - that club's default
abbreviation, such as `"BOS"` - to pick which one, so renaming the second club
of a division does not land on the first. Without `slot` a club is placed by
its abbreviation, then its conference and division. `stadium` is a name (or
`{ "name": "..." }`); the rest of the stadium stays as the slot's. The
stadium's name shows under the score of every home game.

```json
{ "slot": "BOS", "abbrev": "BAY", "nickname": "Knights", "stadium": "Example Park" }
```

Files using `slot`, `stadium` or round names need Fourth & Forever 1.1 or
later; older builds ignore them.

## Coaches and front office

Any club can also carry its general manager, coaching staff and schemes:

```json
"gm": { "name": "First Last", "aggression": 0.6, "winNow": 0.8, "loyalty": 0.5, "risk": 0.4 },
"offenseScheme": "OFF_WEST_COAST",
"defenseScheme": "DEF_43_OVER",
"staff": {
  "headCoach": { "name": "First Last", "age": 58, "contractYears": 3,
                 "ratings": { "development": 80, "gameplan": 85, "adjustments": 75,
                              "discipline": 70, "motivation": 90, "evaluation": 65 } },
  "offensiveCoordinator": "First Last",
  "defensiveCoordinator": { "name": "First Last", "tendencies": { "blitzRate": 0.35 } },
  "specialTeamsCoordinator": "First Last",
  "positionCoaches": { "QB": "First Last", "DT": "First Last", "EDGE": "First Last" }
}
```

- **Slots:** head coach, three coordinators, and a coach for each of QB RB WR
  TE OL EDGE DT LB CB S ST. The same person can fill more than one (a
  defensive line coach who also coaches the edge). A slot you leave out keeps
  a made-up coach, and the import tells you which.
- **A coach** can be just a name. Ratings (0-100) you leave out, and age
  (20-95), `contractYears` (0-10) and `hotSeat` (0-100, how close he is to
  being fired), come from the made-up coach he replaces. A rating, contract
  or hot seat out of range is pulled into range, and an age out of range is
  ignored. The import lists either one.
- **Schemes:** OFF_WIDE_ZONE, OFF_GAP_POWER, OFF_AIR_RAID, OFF_WEST_COAST,
  OFF_SPREAD_OPTION, OFF_VERTICAL, OFF_RUN_HEAVY_PRO; DEF_43_OVER,
  DEF_43_UNDER, DEF_34_TWO_GAP, DEF_34_ONE_GAP, DEF_425_NICKEL, DEF_TAMPA_2,
  DEF_COVER3_MATCH, DEF_MAN_BLITZ, DEF_335_MULTIPLE. Leave them out and the
  club runs its coordinators' schemes. A head coach can come from the
  defense: give him a defensive scheme and the club's defense runs it,
  unless the club or its defensive coordinator names another.
- **GM tendencies** (0-1): how much he spends on one player, how all-in he
  is, how hard he keeps his own, and how much risk he takes. You are the GM
  of the club you pick; the others' tendencies drive their moves.

A flat list also works - `{ "players": [ ... ] }` or just `[ ... ]` - with a
`"team": "KC"` on each player. So does a CSV with the same column names.

## If something is off

The club picker lists what the import did: how many players were read, where
each club was placed, any rows skipped (an unknown position, say), and any
fields the game did not understand. Fix the file and import it again - the
same file always builds the same league.
