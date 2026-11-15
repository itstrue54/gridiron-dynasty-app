package com.nflsim.data.roster

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Conference
import com.nflsim.engine.model.Division
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.season.DynastyEngine
import com.nflsim.engine.season.PracticeSquads
import com.nflsim.engine.season.RosterMoves
import com.nflsim.engine.season.Transactions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SPEC 9.4: the user's own rosters, from a JSON file, as a league. */
class LeagueImportTest {

    /** A roster file shaped like a real one: [count] players for a club, from a generated team's men. */
    private fun players(count: Int, from: Int): String {
        val donor = LeagueGenerator.generate(2026, 500L + from).players.filter { it.teamId != null }.take(count)
        return donor.mapIndexed { i, p ->
            """{"name":"Test Player$from-$i","position":"${p.position.label}","overall":${60 + i % 30},"age":${23 + i % 10},"number":${i + 1}}"""
        }.joinToString(",")
    }

    private val file = """
        {"teams":[
          {"abbrev":"KC","city":"Kansas City","nickname":"Drovers","conference":"American","division":"West","players":[${players(60, 1)}]},
          {"abbrev":"PHI","city":"Philadelphia","nickname":"Ironsides","conference":"Continental","division":"East","players":[${players(20, 2)}]}
        ]}
    """.trimIndent()

    @Test
    fun `his clubs take their places, named as he wrote them`() {
        val r = LeagueImport.build(file, 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        assertTrue(r.errors.isEmpty(), "${r.errors}")
        assertEquals(32, league.teams.size)
        assertEquals(32, league.teams.map { it.abbrev }.distinct().size, "abbreviations stay unique")
        val kc = league.teams.single { it.abbrev == "KC" }
        assertEquals("Kansas City Drovers", kc.name)
        assertEquals(Conference.AMERICAN, kc.conference)
        assertEquals(Division.WEST, kc.division)
        val phi = league.teams.single { it.abbrev == "PHI" }
        assertEquals(Conference.CONTINENTAL to Division.EAST, phi.conference to phi.division)
        // Every division still has four clubs.
        assertTrue(league.teams.groupBy { it.conference to it.division }.values.all { it.size == 4 })
    }

    @Test
    fun `his players are on his clubs, under contract, and the extras on the squad`() {
        val league = LeagueImport.build(file, 2026, 7L).league!!
        val byId = league.playersById
        val kc = league.teams.single { it.abbrev == "KC" }
        val roster = kc.roster.map { byId.getValue(it) }
        assertEquals(Transactions.ROSTER_LIMIT, roster.size, "60 in the file, 53 on the roster")
        assertTrue(roster.all { it.contract != null && it.teamId == kc.id }, "all under contract")
        val squad = kc.practiceSquad.map { byId.getValue(it) }
        assertTrue(squad.isNotEmpty() && squad.all { it.status == PlayerStatus.PRACTICE_SQUAD })
        assertTrue((roster + squad).count { it.name.startsWith("Test Player1-") } == 60, "all 60 kept, roster or squad")
        // A club with 20 men still fields a team: the generated men fill the rest.
        val phi = league.teams.single { it.abbrev == "PHI" }
        val phiRoster = phi.roster.map { byId.getValue(it) }
        assertEquals(20, phiRoster.count { it.name.startsWith("Test Player2-") })
        assertTrue(phiRoster.size >= 46, "enough to dress: ${phiRoster.size}")
        // No roster points at a player who is not in the league.
        assertTrue(league.teams.all { t -> (t.roster + t.practiceSquad).all { it in byId } })
    }

    /** A full club as a real file gives it: a generated team's 53 and squad, renamed, less [without]. */
    private fun fullClub(abbrev: String, seed: Long, without: Set<String>): String {
        val donor = LeagueGenerator.generate(2026, seed)
        val team = donor.teams.first()
        val men = (team.roster + team.practiceSquad).map { donor.playersById.getValue(it) }
            .filter { it.position.label !in without }
        val players = men.mapIndexed { i, p ->
            """{"name":"Real $abbrev$i","position":"${p.position.label}","overall":${overall(p)},"age":27}"""
        }.joinToString(",")
        return """{"abbrev":"$abbrev","conference":"American","division":"North","players":[$players]}"""
    }

    @Test
    fun `a club listed in full gets no invented players - no fullback if it carries none`() {
        val r = LeagueImport.build("""{"teams":[${fullClub("BAL", 41L, setOf("FB"))}]}""", 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        val byId = league.playersById
        val bal = league.teams.single { it.abbrev == "BAL" }
        val roster = bal.roster.map { byId.getValue(it) }
        val squad = bal.practiceSquad.map { byId.getValue(it) }
        assertEquals(Transactions.ROSTER_LIMIT, roster.size)
        assertTrue((roster + squad).all { it.name.startsWith("Real BAL") }, "every man is from the file: ${(roster + squad).filterNot { it.name.startsWith("Real") }.map { it.position.label }}")
        assertTrue(roster.none { it.position == com.nflsim.engine.model.Position.FB }, "no fullback was listed, none was made up")
        // No generated man is left claiming the club off its roster.
        assertTrue(league.players.filter { it.teamId == bal.id }.all { it.id in bal.roster })
        // It plays without one: the offence lines up two backs from the running backs.
        var d = DynastyEngine.start(league, 2026, 7L, bal.id)
        repeat(2) { d = DynastyEngine.advance(d) }
        assertEquals(3, d.week)
    }

    @Test
    fun `his squad keeps the CBA's six veteran places, and the veterans past them go to the street`() {
        // 53 for the roster, then 16 extras: ten veterans and six in their first or second year.
        val donor = LeagueGenerator.generate(2026, 43L)
        val team = donor.teams.first()
        val men = (team.roster + team.practiceSquad).map { donor.playersById.getValue(it) }.take(69)
        val ranked = men.sortedByDescending { overall(it) }
        val players = ranked.mapIndexed { i, p ->
            val exp = if (i < 53 || i % 8 < 5) 6 else 1
            """{"name":"Real PIT$i","position":"${p.position.label}","overall":${overall(p)},"experience":$exp}"""
        }.joinToString(",")
        val r = LeagueImport.build("""{"teams":[{"abbrev":"PIT","conference":"American","division":"North","players":[$players]}]}""", 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        val byId = league.playersById
        val pit = league.teams.single { it.abbrev == "PIT" }
        val squad = pit.practiceSquad.map { byId.getValue(it) }
        assertTrue(squad.count(PracticeSquads::isVeteran) <= PracticeSquads.VETERANS, squad.map { it.accruedSeasons }.toString())
        assertTrue(squad.groupBy { it.position }.values.all { it.size <= PracticeSquads.PER_POSITION })
        // Nobody is lost: a man with no squad place is a free agent.
        val placed = (pit.roster + pit.practiceSquad).map { byId.getValue(it).name }.toSet()
        val street = league.players.filter { it.name.startsWith("Real PIT") && it.name !in placed }
        assertTrue(street.isNotEmpty() && street.all { it.teamId == null && it.status != PlayerStatus.PRACTICE_SQUAD })
        assertTrue(r.notes.any { "had no practice squad place" in it }, "${r.notes}")
    }

    @Test
    fun `experience in the file is his accrued seasons, and his age when the file has none`() {
        val r = LeagueImport.build(
            """{"teams":[{"abbrev":"KC","conference":"American","division":"West","players":[
                {"name":"Second Year","position":"WR","overall":60,"experience":1},
                {"name":"Old Hand","position":"WR","overall":60,"age":33,"experience":11}]}]}""",
            2026, 7L,
        )
        val league = assertNotNull(r.league, "${r.errors}")
        val second = league.players.single { it.name == "Second Year" }
        assertEquals(1, second.accruedSeasons)
        assertEquals(23, second.age(2026), "his age from his seasons, not a guess")
        assertTrue(!PracticeSquads.isVeteran(second))
        val old = league.players.single { it.name == "Old Hand" }
        assertEquals(11, old.accruedSeasons)
        assertEquals(33, old.age(2026))
    }

    /** A full club as [fullClub] gives it, with [hurt] more men listed with [status]. */
    private fun clubWithHurt(abbrev: String, seed: Long, hurt: Int, status: String, extra: String = ""): String {
        val club = fullClub(abbrev, seed, emptySet())
        val injured = (0 until hurt).joinToString(",") {
            """{"name":"Hurt $abbrev$it","position":"WR","overall":80,"status":"$status"$extra}"""
        }
        return club.replace("\"players\":[", "\"players\":[$injured,")
    }

    @Test
    fun `his injured reserve is on his club, paid, and off the 53`() {
        val r = LeagueImport.build("""{"teams":[${clubWithHurt("ARI", 44L, 3, "RES")}]}""", 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        val ari = league.teams.single { it.abbrev == "ARI" }
        val men = ari.roster.map { league.playersById.getValue(it) }
        val reserve = men.filter { it.status == PlayerStatus.IR }
        assertEquals(setOf("Hurt ARI0", "Hurt ARI1", "Hurt ARI2"), reserve.map { it.name }.toSet())
        assertTrue(reserve.all { it.contract != null && it.teamId == ari.id && it.injuryWeeks >= RosterMoves.IR_WEEKS })
        assertEquals(Transactions.ROSTER_LIMIT, RosterMoves.active(league, ari.id).size, "the 53 are all healthy")
        assertTrue(ari.practiceSquad.none { league.playersById.getValue(it).name.startsWith("Hurt") })
        // His 53 healthy men are his whole roster: the three on reserve did not make him short.
        assertTrue(men.all { it.name.startsWith("Real") || it.name.startsWith("Hurt") }, "nobody invented")
        assertTrue(r.notes.any { "3 on reserve lists" in it }, "${r.notes}")
    }

    @Test
    fun `an imported man on reserve comes back when he is healed`() {
        val r = LeagueImport.build(
            """{"teams":[${clubWithHurt("SEA", 45L, 1, "IR", ""","injuryWeeks":5""")}]}""", 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        val sea = league.teams.single { it.abbrev == "SEA" }
        val hurt = league.players.single { it.name == "Hurt SEA0" }
        assertEquals(5, hurt.injuryWeeks)
        var d = DynastyEngine.start(league, 2026, 7L, sea.id)
        repeat(7) { d = DynastyEngine.advance(d) }
        val back = d.league.players.single { it.name == "Hurt SEA0" }
        assertEquals(0, back.injuryWeeks, "healed")
        assertTrue(back.id in d.league.team(sea.id).roster, "still his club's")
    }

    @Test
    fun `PUP, NFI and designated to return each land on their own list`() {
        val hurt = listOf(
            """{"name":"On Pup","position":"LB","overall":80,"status":"PUP"}""",
            """{"name":"On Nfi","position":"TE","overall":70,"status":"RSN"}""",
            """{"name":"Coming Back","position":"WR","overall":75,"status":"RSR"}""",
        ).joinToString(",")
        val club = fullClub("GB", 46L, emptySet()).replace("\"players\":[", "\"players\":[$hurt,")
        val r = LeagueImport.build("""{"teams":[$club]}""", 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        fun man(n: String) = league.players.single { it.name == n }
        assertEquals(PlayerStatus.PUP, man("On Pup").status)
        assertEquals(PlayerStatus.NFI, man("On Nfi").status)
        val back = man("Coming Back")
        assertEquals(PlayerStatus.IR, back.status)
        assertTrue(com.nflsim.engine.season.InjuredReserve.designated(back), "his window is open")
        val gb = league.teams.single { it.abbrev == "GB" }
        assertEquals(1, gb.returnDesignations, "and it is one of the club's eight")
        assertTrue(listOf("On Pup", "On Nfi", "Coming Back").all { man(it).id in gb.roster })
        assertEquals(Transactions.ROSTER_LIMIT, RosterMoves.active(league, gb.id).size)
    }

    @Test
    fun `a game status is the games the injury costs him this week`() {
        val r = LeagueImport.build(
            """{"teams":[{"abbrev":"KC","conference":"American","division":"West","players":[
                {"name":"Out Man","position":"WR","overall":70,"status":"Out"},
                {"name":"Maybe Man","position":"WR","overall":70,"status":"Questionable"},
                {"name":"Long Out","position":"WR","overall":70,"status":"Out","injuryWeeks":3},
                {"name":"Odd Man","position":"WR","overall":70,"status":"Sidelined"}]}]}""",
            2026, 7L,
        )
        val league = assertNotNull(r.league, "${r.errors}")
        fun man(n: String) = league.players.single { it.name == n }
        assertEquals(PlayerStatus.ACTIVE to 1, man("Out Man").status to man("Out Man").injuryWeeks)
        assertEquals(0, man("Maybe Man").injuryWeeks)
        assertEquals(3, man("Long Out").injuryWeeks)
        assertEquals(PlayerStatus.ACTIVE to 0, man("Odd Man").status to man("Odd Man").injuryWeeks)
        assertTrue(r.report!!.warnings.any { "unknown status 'Sidelined'" in it.message })
    }

    @Test
    fun `a full club with nobody at a position the game needs keeps one, and says so`() {
        val r = LeagueImport.build("""{"teams":[${fullClub("CIN", 42L, setOf("FB", "K"))}]}""", 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        val cin = league.teams.single { it.abbrev == "CIN" }
        val invented = cin.roster.map { league.playersById.getValue(it) }.filterNot { it.name.startsWith("Real") }
        assertEquals(listOf(com.nflsim.engine.model.Position.K), invented.map { it.position })
        assertTrue(r.notes.any { "no K in the file" in it }, "${r.notes}")
    }

    @Test
    fun `the same file makes the same league`() {
        assertEquals(LeagueImport.build(file, 2026, 7L).league, LeagueImport.build(file, 2026, 7L).league)
    }

    @Test
    fun `a flat list of players names its clubs by team`() {
        val flat = """[{"name":"A One","position":"QB","team":"DAL","overall":85},
                       {"name":"B Two","position":"WR","team":"DAL"},
                       {"name":"C Three","position":"CB","team":"NYG","ratings":{"spd":92,"mcv":88}}]"""
        val league = assertNotNull(LeagueImport.build(flat, 2026, 3L).league)
        val dal = league.teams.single { it.abbrev == "DAL" }
        assertTrue(dal.roster.any { league.playersById.getValue(it).name == "A One" })
        val c = league.players.single { it.name == "C Three" }
        assertEquals(92, c.ratings[com.nflsim.engine.model.RatingId.SPEED])
    }

    @Test
    fun `a CSV file with a team column works the same way`() {
        val csv = "name,position,team,ovr\nA One,QB,SEA,88\nB Two,HB,SEA,75\n"
        val league = assertNotNull(LeagueImport.build(csv, 2026, 3L).league)
        assertTrue(league.teams.single { it.abbrev == "SEA" }.roster.any { league.playersById.getValue(it).name == "A One" })
    }

    @Test
    fun `bad input says what is wrong`() {
        assertNull(LeagueImport.build("{ not json", 2026, 1L).league)
        assertTrue(LeagueImport.build("{ not json", 2026, 1L).errors.single().startsWith("not valid JSON"))
        val oddPosition = """[{"name":"X","position":"QB","team":"GB"},{"name":"Y","position":"Wizard","team":"GB"}]"""
        val r = LeagueImport.build(oddPosition, 2026, 1L)
        assertNotNull(r.league, "one bad player does not stop the rest")
        assertTrue(r.errors.any { "Wizard" in it }, "${r.errors}")
        val crowded = (1..5).joinToString(",") { """{"abbrev":"T$it","conference":"American","division":"East","players":[{"name":"P$it","position":"QB"}]}""" }
        val placed = LeagueImport.build("""{"teams":[$crowded]}""", 2026, 1L)
        assertTrue(placed.notes.any { "division was full" in it }, "${placed.notes}")
    }

    @Test
    fun `the template imports cleanly as it stands`() {
        val r = LeagueImport.build(RosterJson.template(), 2026, 1L)
        val league = assertNotNull(r.league, "${r.errors}")
        assertTrue(r.errors.isEmpty(), "${r.errors}")
        assertTrue(r.report!!.unknownColumns.isEmpty(), "every field the template uses is one the importer knows: ${r.report!!.unknownColumns}")
        assertEquals("Example City Examples", league.teams.single { it.abbrev == "EXA" }.name)
        assertEquals(5, r.report!!.imported)
        // Only a sheet he wrote can be unclear; a player given just an overall is not warned about.
        assertTrue(r.report!!.warnings.filter { "clearly favour" in it.message }.all { it.player == "Jordan Model" },
            "${r.report!!.warnings}")
    }

    @Test
    fun `an imported league plays`() {
        val league = LeagueImport.build(file, 2026, 7L).league!!
        var d = DynastyEngine.start(league, 2026, 7L, league.teams.single { it.abbrev == "KC" }.id)
        repeat(2) { d = DynastyEngine.advance(d) }
        assertEquals(3, d.week)
        assertTrue(d.lastGame!!.playByPlay.isNotEmpty())
    }

    @Test
    fun `a renamed club takes the slot it names, not the first in its division`() {
        val text = """{"teams":[{"slot":"BOS","abbrev":"BAY","nickname":"Knights","conference":"American","division":"East"}]}"""
        val league = assertNotNull(LeagueImport.build(text, 2026, 7L).league)
        val bay = league.teams.single { it.abbrev == "BAY" }
        assertEquals("Boston", bay.city)
        assertEquals("Knights", bay.nickname)
        assertEquals("New York", league.teams.single { it.abbrev == "NYS" }.city)
    }

    @Test
    fun `a stadium name replaces only the name`() {
        val text = """{"teams":[{"slot":"NYS","abbrev":"NYS","stadium":"Example Park"}]}"""
        val s = assertNotNull(LeagueImport.build(text, 2026, 7L).league).teams.single { it.abbrev == "NYS" }.stadium
        assertEquals("Example Park", s.name)
        assertEquals(82500, s.capacity)
    }

    @Test
    fun `a stadium given as an object takes its name`() {
        val text = """{"teams":[{"slot":"NYS","abbrev":"NYS","stadium":{"name":"Example Park"}}]}"""
        val s = assertNotNull(LeagueImport.build(text, 2026, 7L).league).teams.single { it.abbrev == "NYS" }.stadium
        assertEquals("Example Park", s.name)
    }

    @Test
    fun `a slot no club has is noted and the club is placed by its division`() {
        val text = """{"teams":[{"slot":"ZZZ","abbrev":"BAY","conference":"American","division":"East"}]}"""
        val r = LeagueImport.build(text, 2026, 7L)
        assertNotNull(r.league).teams.single { it.abbrev == "BAY" }
        assertTrue(r.notes.any { "ZZZ" in it }, "${r.notes}")
    }

    @Test
    fun `a file that only names things imports`() {
        val text = """{"league":{"name":"Example Football League","wildCard":"First Round","divisional":"Second Round"}}"""
        val r = LeagueImport.build(text, 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        assertTrue(r.errors.isEmpty(), "${r.errors}")
        assertEquals("Example Football League", league.names.league)
        assertEquals("First Round", league.names.wildCard)
        assertEquals("Second Round", league.names.divisional)
    }

    @Test
    fun `a club with no players keeps its generated roster`() {
        val text = """{"teams":[{"slot":"BOS","abbrev":"BAY"}]}"""
        val r = LeagueImport.build(text, 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        assertTrue(r.errors.isEmpty(), "${r.errors}")
        assertTrue(league.teams.single { it.abbrev == "BAY" }.roster.size >= Transactions.ROSTER_LIMIT - 5)
    }

    @Test
    fun `a file that names nothing and lists nobody is still an error`() {
        assertNull(LeagueImport.build("""{"teams":[]}""", 2026, 7L).league)
    }

    @Test
    fun `the template imports and names its stadium and rounds`() {
        val r = LeagueImport.build(RosterJson.template(), 2026, 7L)
        val league = assertNotNull(r.league, "${r.errors}")
        assertEquals("Example Field", league.teams.single { it.abbrev == "EXA" }.stadium.name)
        assertEquals("Conference Final", league.names.conferenceChampionship)
    }

    @Test
    fun `a players list with no clubs is still an error, league block or not`() {
        val text = """{"league":{"name":"Example Football League"},"players":[{"name":"Sam Example","position":"QB"}]}"""
        val r = LeagueImport.build(text, 2026, 7L)
        assertNull(r.league)
        assertTrue(r.errors.any { it.startsWith("no clubs") }, "${r.errors}")
    }

    @Test
    fun `a slot that is taken is told apart from one no club has`() {
        val taken = LeagueImport.build("""{"teams":[{"slot":"BOS","abbrev":"BAY"},{"slot":"BOS","abbrev":"HAR"}]}""", 2026, 7L)
        assertTrue(taken.notes.any { it.startsWith("HAR:") && "already taken" in it }, "${taken.notes}")
        val none = LeagueImport.build("""{"teams":[{"slot":"ZZZ","abbrev":"BAY"}]}""", 2026, 7L)
        assertTrue(none.notes.any { it.startsWith("BAY:") && "no club in the game has the slot" in it }, "${none.notes}")
    }
}
