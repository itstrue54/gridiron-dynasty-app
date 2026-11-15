package com.nflsim.data.roster

import com.nflsim.engine.gen.LeagueGenerator
import com.nflsim.engine.model.Contract
import com.nflsim.engine.model.League
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.Team
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.season.PracticeSquads
import com.nflsim.engine.season.Transactions

/**
 * A league built from the user's own roster file (SPEC 9.4): the generated
 * league, with his clubs laid over it. Each club he names takes a slot - by
 * its abbreviation if the generated league has one, else by conference and
 * division - and his players become its roster. A club he does not name
 * stays fictional, so a file with one team works as well as one with 32.
 *
 * Contracts come from the players they replace: his best quarterback takes
 * the generated starter's deal, his second the backup's, so a club's payroll
 * and the cap stay what the league was built around. A club he gives at
 * least 53 players is his real roster and gets no invented ones - no
 * fullback if he lists none - unless it has nobody at all at a position the
 * game cannot play without, which keeps one generated man and says so. A
 * shorter club keeps generated players where he left it short, so it can
 * take the field. Past 53, his extras go to the practice squad.
 */
object LeagueImport {

    data class Result(
        /** Null when nothing usable was in the file. */
        val league: League?,
        val report: ImportReport?,
        /** What was placed where, and anything that did not go as written. */
        val notes: List<String>,
        val errors: List<String>,
    ) {
        val ok: Boolean get() = league != null && errors.isEmpty()
    }

    fun build(text: String, year: Int, seed: Long): Result {
        val errors = mutableListOf<String>()
        val notes = mutableListOf<String>()

        var names: com.nflsim.engine.model.LeagueNames? = null
        val (clubsInFile, table) = if (RosterJson.looksLikeJson(text)) {
            val parsed = RosterJson.parse(text)
            errors += parsed.problems
            names = parsed.names
            parsed.clubs to parsed.table
        } else {
            emptyList<RosterJson.Club>() to Csv.parse(text)
        }
        // Nothing to read: say why once - a file that is not JSON is not also "empty".
        // A file that names things but lists no players still imports (SPEC 9.4).
        val namesSomething = names != null || clubsInFile.isNotEmpty()
        if (table.size < 2 && !namesSomething) {
            return Result(null, null, notes, errors.ifEmpty { listOf("no players in the file") })
        }

        // A flat list names its clubs only by the team each player is on.
        val teamColumn = table.firstOrNull().orEmpty().indexOfFirst { RosterFormat.normalise(it) in RosterFormat.Columns.TEAM }
        val clubs = clubsInFile.ifEmpty {
            if (teamColumn < 0) emptyList()
            else table.drop(1).mapNotNull { it.getOrNull(teamColumn)?.trim()?.uppercase()?.takeIf(String::isNotEmpty) }
                .distinct().map { RosterJson.Club(it, null, null, null, null) }
        }
        // A league block alone names things; players with nowhere to go still need clubs.
        if (clubs.isEmpty() && (names == null || table.size >= 2)) {
            return Result(null, null, notes, errors + "no clubs: give each player a \"team\", or list \"teams\"")
        }
        if (clubs.size > 32) return Result(null, null, notes, errors + "${clubs.size} clubs; a league has 32")
        clubs.groupBy { it.abbrev }.filter { it.value.size > 1 }.keys.forEach { errors += "$it is in the file twice" }

        // The league under the file's names, if it gives them, from the first note on.
        val base = LeagueGenerator.generate(year, seed).let { l -> names?.let { l.copy(names = it) } ?: l }
        val slots = placeClubs(base, clubs, notes)

        val result = RosterImporter.importTable(
            // No player rows: a header alone reads as nobody, not as an empty file.
            if (table.size < 2) listOf(listOf("name", "position")) else table, year, seed,
            firstPlayerId = (base.players.maxOf { it.id.v }) + 1,
            teamIdFor = { abbrev -> slots.entries.firstOrNull { it.value.abbrev == abbrev }?.key },
            rowOffset = if (RosterJson.looksLikeJson(text)) 1 else 2,
        )
        errors += result.report.errors.map { "player ${it.row} (${it.player}): ${it.message}" }

        // The clubs, renamed, with every other club's abbreviation kept clear of theirs.
        val taken = slots.values.map { it.abbrev }.toSet()
        var teams = base.teams.map { t ->
            val club = slots[t.id]
            when {
                club != null -> t.copy(abbrev = club.abbrev, city = club.city ?: t.city, nickname = club.nickname ?: t.nickname,
                    stadium = club.stadium?.let { t.stadium.copy(name = it) } ?: t.stadium)
                t.abbrev in taken -> t.copy(abbrev = t.abbrev + "X").also { notes += "the fictional ${t.name} are ${it.abbrev} now: ${t.abbrev} is yours" }
                else -> t
            }
        }

        val imported = result.players.groupBy { it.teamId }
        val byId = base.players.associateBy { it.id }.toMutableMap()
        val dropped = mutableSetOf<Int>()
        val free = mutableListOf<Player>()

        teams = teams.map { team ->
            if (team.id !in slots) return@map team
            val all = imported[team.id].orEmpty()
            if (all.isEmpty()) { notes += "${team.abbrev}: no players in the file, kept the generated roster"; return@map team }
            // Injured reserve: his, paid, and off the 53 until healed (RosterMoves) - never a place on it or the squad.
            val (hurt, mine) = all.partition(com.nflsim.engine.season.InjuredReserve::onReserve)
            val reserve = hurt.map { it.copy(teamId = team.id, contract = Contract.of(2, Contract.MIN_BASE_SALARY * 2, year)) }
            val generated = team.roster.mapNotNull { byId[it] }
            val onRoster = mutableListOf<Player>()
            // A club he lists in full is his real roster: nobody is invented for it.
            val complete = mine.size >= Transactions.ROSTER_LIMIT
            // Position by position: his men take the generated men's deals in order.
            (mine.map { it.position } + generated.map { it.position }).distinct().forEach { pos ->
                val his = mine.filter { it.position == pos }.sortedByDescending { overall(it) }
                val theirs = generated.filter { it.position == pos }.sortedByDescending { it.capHit(year) }
                his.forEachIndexed { k, p ->
                    val deal = theirs.getOrNull(k)?.contract ?: Contract.of(2, Contract.MIN_BASE_SALARY * 2, year)
                    theirs.getOrNull(k)?.let { dropped += it.id.v }
                    onRoster += p.copy(teamId = team.id, status = PlayerStatus.ACTIVE, contract = deal)
                }
                val unreplaced = theirs.drop(his.size)
                val kept = when {
                    // A partial club: the generated men he did not replace stay, so it can dress.
                    !complete -> unreplaced
                    // A full club with nobody at a position the game cannot play without keeps one.
                    his.isEmpty() && pos !in OPTIONAL_POSITIONS -> unreplaced.take(1).onEach {
                        notes += "${team.abbrev}: no ${pos.label} in the file, kept a generated one"
                    }
                    else -> emptyList()
                }
                onRoster += kept
                unreplaced.filterNot { it in kept }.forEach { dropped += it.id.v }
            }
            // Past 53, the best of his extras go to the practice squad as the CBA counts its places - six
            // veterans, a full squad - and the rest to the street.
            val ranked = onRoster.sortedByDescending { overall(it) }
            val keep = ranked.take(Transactions.ROSTER_LIMIT)
            val over = ranked.drop(Transactions.ROSTER_LIMIT)
            val squad = mutableListOf<Player>()
            over.forEach { p ->
                if (PracticeSquads.hasRoom(squad, p)) squad += p.copy(teamId = null, status = PlayerStatus.PRACTICE_SQUAD, contract = null)
                else free += p.copy(teamId = null, contract = null)
            }
            val street = over.size - squad.size
            if (street > 0) notes += "${team.abbrev}: $street of his extras had no practice squad place " +
                "(${PracticeSquads.SIZE} places, ${PracticeSquads.VETERANS} for veterans, ${PracticeSquads.PER_POSITION} a position) and are free agents"
            // The generated squad makes way for his, and fills only the places his men leave.
            val squadIds = when {
                complete -> squad.map { it.id }
                squad.isEmpty() -> team.practiceSquad
                else -> {
                    val held = squad.toMutableList()
                    team.practiceSquad.filterNot { it.v in dropped }.mapNotNull { byId[it] }
                        .forEach { if (PracticeSquads.hasRoom(held, it)) held += it }
                    held.map { it.id }
                }
            }
            team.practiceSquad.filterNot { it in squadIds }.forEach { dropped += it.v }
            (keep + squad + reserve).forEach { byId[it.id] = it }
            notes += "${team.abbrev}: ${all.size} players from the file" +
                (if (over.isNotEmpty()) ", ${squad.size} to the practice squad" else "") +
                if (reserve.isNotEmpty()) ", ${reserve.size} on reserve lists" else ""
            // A man the file has designated to return has spent one of his club's eight.
            team.copy(roster = (keep + reserve).map { it.id }, practiceSquad = squadIds,
                returnDesignations = reserve.count { it.returnDesignations > 0 })
        }
        // Players named to no club in the file are free agents.
        result.players.filter { it.teamId == null }.forEach { free += it.copy(status = PlayerStatus.ACTIVE, contract = null) }
        free.forEach { byId[it.id] = it }
        dropped.forEach { byId.remove(com.nflsim.engine.model.PlayerId(it)) }

        // Front offices, staffs and schemes, for the clubs the file gives them.
        val league = StaffImport.apply(base.copy(teams = teams, players = byId.values.sortedBy { it.id.v }), slots, seed, notes)
        return Result(league, result.report, notes, errors)
    }

    /**
     * Positions a club can go without: the offence lines up two running backs
     * when a formation calls for a fullback it does not have (Lineup).
     */
    private val OPTIONAL_POSITIONS = setOf(com.nflsim.engine.model.Position.FB)

    /** Which generated slot each of his clubs takes. */
    private fun placeClubs(base: League, clubs: List<RosterJson.Club>, notes: MutableList<String>): Map<TeamId, RosterJson.Club> {
        val out = linkedMapOf<TeamId, RosterJson.Club>()
        fun free(t: Team) = t.id !in out
        clubs.forEach { club ->
            val fits = { t: Team ->
                (club.conference == null || t.conference == club.conference) &&
                    (club.division == null || t.division == club.division)
            }
            val named = club.slot?.let { s -> base.teams.firstOrNull { free(it) && it.abbrev == s } }
            if (club.slot != null && named == null) notes += "${club.abbrev}: " +
                (if (base.teams.any { it.abbrev == club.slot }) "the slot '${club.slot}' is already taken by another club"
                else "no club in the game has the slot '${club.slot}'") + ", placed by its abbreviation and division"
            val slot = named
                ?: base.teams.firstOrNull { free(it) && it.abbrev == club.abbrev && fits(it) }
                ?: base.teams.firstOrNull { free(it) && fits(it) }
                ?: base.teams.firstOrNull { free(it) && (club.conference == null || it.conference == club.conference) }
                    ?.also { notes += "${club.abbrev}: its division was full, placed in the ${base.divisionName(it)}" }
                ?: base.teams.first(::free)
                    .also { notes += "${club.abbrev}: its conference was full, placed in the ${base.divisionName(it)}" }
            out[slot.id] = club
        }
        return out
    }
}
