package com.nflsim.engine.offseason

import com.nflsim.engine.gen.PlayerGenerator
import com.nflsim.engine.econ.MarketValue
import com.nflsim.engine.econ.Production
import com.nflsim.engine.model.Contract
import com.nflsim.engine.model.League
import com.nflsim.engine.model.PickAsset
import com.nflsim.engine.model.Player
import com.nflsim.engine.model.PlayerStatus
import com.nflsim.engine.model.Position
import com.nflsim.engine.model.Team
import com.nflsim.engine.model.TeamId
import com.nflsim.engine.ratings.Scheme
import com.nflsim.engine.ratings.SchemeCatalog
import com.nflsim.engine.ratings.overall
import com.nflsim.engine.ratings.schemeFit
import com.nflsim.engine.rng.Rng
import com.nflsim.engine.rng.shuffled
import com.nflsim.engine.rng.SplitMixRng
import com.nflsim.engine.season.AwardVoting
import com.nflsim.engine.model.PlayerId
import com.nflsim.engine.model.RetiredCareer
import com.nflsim.engine.model.SeasonRecord
import com.nflsim.engine.season.Awards
import com.nflsim.engine.season.HallOfFame
import com.nflsim.engine.season.Dynasty
import com.nflsim.engine.season.DynastyPhase
import com.nflsim.engine.season.ScheduleGenerator
import com.nflsim.engine.season.Standings
import kotlinx.serialization.Serializable

@Serializable
data class Retirement(
    val player: Int,
    val name: String,
    val position: String,
    val age: Int,
    val overall: Int,
    /** Why he went. Walking away on your own terms reads differently. */
    val reason: String = "retired",
)

@Serializable
data class Development(val player: Int, val name: String, val position: String, val delta: Int, val note: String?)

@Serializable
data class Signing(
    val player: Int,
    val name: String,
    val position: String,
    val team: Int,
    /** Annual value, in thousands. */
    val value: Int,
    val years: Int = 1,
    /** What he was worth. value over market is what the auction cost. */
    val market: Int = 0,
    /** How many teams were bidding. One is a bargain; four is a problem. */
    val suitors: Int = 1,
)

/**
 * One club's offseason in money, in thousands - enough to tell a reckless
 * front office from a careful one by its books rather than its profile.
 */
@Serializable
data class TeamMoney(
    val faPaid: Int = 0,
    val faMarket: Int = 0,
    val keptPaid: Int = 0,
    val keptMarket: Int = 0,
    /** Own players kept before the market opened. */
    val keptCount: Int = 0,
    /** Contracts above 6m on the books once the offseason is done. */
    val bigContracts: Int = 0,
    /** Of those, how many run past 1.5x what the player is worth now. */
    val overpaid: Int = 0,
    /** Dead money on the books this offseason, carried and new. */
    val deadMoney: Int = 0,
    val casualties: Int = 0,
    /** Summed ages and head count of the roster the club takes into the season. */
    val rosterAgeSum: Int = 0,
    val rosterSize: Int = 0,
    /** Auction signings aged 29 and over, and what they cost against market. */
    val vetSigned: Int = 0,
    val vetPaid: Int = 0,
    val vetMarket: Int = 0,
    /** Last season's win percentage in thousandths - the record a free agent sees. */
    val winPermille: Int = 0,
    /** Stars this club traded young players for. */
    val starsBought: Int = 0,
)

/** What happened between seasons, for the news screen. */
@Serializable
data class OffseasonReport(
    val year: Int,
    val retirementCount: Int = 0,
    val retirements: List<Retirement> = emptyList(),
    val risers: List<Development> = emptyList(),
    val fallers: List<Development> = emptyList(),
    val draftPicks: List<DraftPick> = emptyList(),
    val signings: List<Signing> = emptyList(),
    val releases: List<Release> = emptyList(),
    val yourPicks: List<DraftPick> = emptyList(),
    val capCasualties: Int = 0,
    /** Signings a full roster made by releasing a worse player at the position. */
    val upgradeCount: Int = 0,
    /** Every club's money, keyed by team id. The lists above are cut to twenty. */
    val moneyByTeam: Map<Int, TeamMoney> = emptyMap(),
    /** Players cut to reach 53, how many had only just arrived, and their dead money. */
    val cutdownCount: Int = 0,
    val cutdownFresh: Int = 0,
    val cutdownDeadMoney: Int = 0,
    /** Stars traded to contenders, and the young players who went the other way. */
    val starTrades: Int = 0,
    /** Men sold off a club's block at its season-end review (TradeBlock). */
    val shopTrades: Int = 0,
    /**
     * Men released at the clubs' season-end reviews, every one of them:
     * [releases] keeps only the league's twenty best men cut.
     */
    val reviewReleases: Int = 0,
    val youngTraded: Int = 0,
    /** Fifth-year options on first-round rookie deals, taken and turned down. */
    val optionsExercised: Int = 0,
    val optionsDeclined: Int = 0,
    /** Draft picks that changed hands this offseason. */
    val pickTrades: List<PickTrade> = emptyList(),
    /** SPEC 7 phase 1: the season's awards, All-Pro teams and Pro Bowl. */
    val awards: com.nflsim.engine.season.Awards = com.nflsim.engine.season.Awards(),
    /** SPEC 7 phase 5: franchise and transition tags, and transition players kept. */
    val tags: List<Tag> = emptyList(),
    val transitionKept: Int = 0,
    /** SPEC 7 phase 2: head coaches replaced. */
    val coachingChanges: List<CoachingChange> = emptyList(),
    /** SPEC 7 phase 2: coordinators other clubs promoted to head coach. */
    val promotions: List<Promotion> = emptyList(),
    /** SPEC 7 phase 2: coaches who retired from a club's staff. */
    val coachRetirements: List<CoachRetirement> = emptyList(),
    /** SPEC 7 phase 2: general managers replaced. */
    val gmChanges: List<GmChange> = emptyList(),
    /** Every free agent signed, not just the twenty the news screen lists. */
    val signingCount: Int = 0,
    /** What players told their clubs they wanted. */
    val wishes: List<Wish> = emptyList(),
    val tradeRequests: Int = 0,
    val trades: List<TradeMove> = emptyList(),
    /** Players a team kept before the market opened. */
    val extensionCount: Int = 0,
    /** Where the offseason's money went, in thousands per year committed. */
    val extensionSpend: Int = 0,
    val auctionSpend: Int = 0,
    val fillSpend: Int = 0,
    /** Mean roster size once the cap was enforced, before anyone was signed. */
    val underContract: Int = 0,
    /**
     * Contracts worth cutting, by how far past the player's value they run.
     * Zero cap casualties is either a market with no bad contracts in it or a
     * threshold set where nothing can reach; this is how to tell.
     */
    val overpaidBy30: Int = 0,
    val overpaidBy50: Int = 0,
    val overpaidBy70: Int = 0,
    /** Auction signings only, and what they cost against market. */
    val auctionCount: Int = 0,
    val auctionOverpay: Float = 0f,
    val auctionContested: Int = 0,
    /** Cap space left league-wide once the market closed, per team. */
    val meanCapSpace: Int = 0,
    /** Teams with less than ten million to their name. */
    val teamsTightOnCap: Int = 0,
    /** Cap space per team, keyed by team id, once the market has closed. */
    val capSpaceByTeam: Map<Int, Int> = emptyMap(),
    // ---- talent flow, for the health check ----
    /** Mean overall of everyone who left the league this offseason. */
    val retiredMean: Float = 0f,
    val draftedCount: Int = 0,
    /** Rookies who arrive already able to start. The elite pipeline. */
    val draftedStarters: Int = 0,
    /** Mean overall of the incoming draft class, as drafted. */
    val draftedMean: Float = 0f,
    /** Average rating points gained or lost per player in development. */
    val developmentNet: Float = 0f,
    /**
     * The same figure split by age bracket. A league that slides is either
     * failing to develop its young players or punishing its old ones too
     * hard, and the aggregate cannot tell those apart.
     */
    val developmentByAge: Map<String, Float> = emptyMap(),
    /**
     * The same figure per team, keyed by team id. Coaching is only worth a
     * hiring screen if a good staff visibly out-develops a bad one, and a
     * league-wide average is exactly the number that cannot show it.
     */
    val developmentByTeam: Map<Int, Float> = emptyMap(),
    /**
     * Per team again, but only players 24 and under - the ones coaching can
     * actually reach. SPEC 7.1 applies the coach multiplier to the growth
     * branch and not to decline, so a whole-roster average measures a team's
     * age profile far more than it measures its staff.
     */
    val youngDevelopmentByTeam: Map<Int, Float> = emptyMap(),
)

/**
 * The year turning over.
 *
 * Order matters and is not arbitrary: players retire before anyone develops
 * (a 38 year old should not gain a point on his way out), contracts expire
 * before the draft so needs are honest, the cap is enforced before the draft
 * so team needs reflect the roster a team can afford, and free agency runs
 * after the draft so a team that took a corner in round one is not still
 * shopping for one. Whatever the market leaves unfilled is filled last, at
 * the minimum, by players nobody bid on.
 */
object OffseasonEngine {

    /** The whole offseason, with the AI drafting for every club. */
    fun run(season: Dynasty, rng: Rng = SplitMixRng(season.seed + season.year)): Pair<Dynasty, OffseasonReport> =
        runToDraft(season, rng).finish()

    /**
     * Everything up to the draft, so a club can look at the board before it
     * picks (SPEC 8.5). The offseason is not saved half-finished: the pause
     * lives in memory, and the phases before the draft are deterministic, so
     * a club that puts the phone down simply runs them again.
     */
    fun runToDraft(season: Dynasty, rng: Rng = SplitMixRng(season.seed + season.year)): DraftPause =
        runToContracts(season, rng).decide(null)

    /**
     * Everything up to re-signing, so the user's club can decide its own
     * expiring players - who to keep, who to tag, who to let walk - before
     * the league's clubs decide theirs. Like the draft, the pause lives in
     * memory and everything before it is deterministic.
     */
    /**
     * SPEC 7 phase 2's coaching carousel, exactly as this spring's offseason
     * will run it. The user's staffing window reads it to see which coaches
     * the league is about to let go (Staffing.market); it is deterministic,
     * so what the window shows is what happens.
     */
    fun springCarousel(season: Dynasty, rng: Rng = SplitMixRng(season.seed + season.year)): CoachingCarousel.Result {
        val newYear = season.year + 1
        val standings = Standings(season.league, season.results, rng.split("order|$newYear"))
        val previousWinPct = season.lastOffseason?.moneyByTeam?.mapValues { it.value.winPermille / 1000f }
            ?: emptyMap()
        return CoachingCarousel.run(
            season.league, { id -> standings.record(id).winPct.toFloat() },
            season.playoffs.flatMap { listOf(it.home.v, it.away.v) }.toSet(),
            previousWinPct, rng.split("carousel|$newYear"), season.userTeamId,
            reserved = season.pendingHires.filter { it.coach > 0 }.map { com.nflsim.engine.model.CoachId(it.coach) }.toSet(),
        )
    }

    /**
     * SPEC 7 phase 2's owners, as this spring's offseason will run them over
     * [league] - the coaching carousel's result - for the user's window to
     * see which general managers the league lets go (Staffing.gmMarket).
     */
    fun springGms(season: Dynasty, league: League, rng: Rng = SplitMixRng(season.seed + season.year)): GmCarousel.Result {
        val newYear = season.year + 1
        val standings = Standings(season.league, season.results, rng.split("order|$newYear"))
        val previousWinPct = season.lastOffseason?.moneyByTeam?.mapValues { it.value.winPermille / 1000f }
            ?: emptyMap()
        return GmCarousel.run(
            league, { id -> standings.record(id).winPct.toFloat() }, previousWinPct, season.userTeamId, newYear,
            rng.split("gms|$newYear"), reserved = setOfNotNull(season.pendingGm),
        )
    }

    fun runToContracts(season: Dynasty, rng: Rng = SplitMixRng(season.seed + season.year)): ContractsPause {
        val oldYear = season.year
        val newYear = oldYear + 1

        // Standings read the league as it finished the season, and take a
        // named rng split rather than drawing from the caller's stream, so
        // building them first changes nothing.
        val standings = Standings(season.league, season.results, rng.split("order|$newYear"))
        val winPct: (TeamId) -> Float = { id -> standings.record(id).winPct.toFloat() }
        val previousWinPct = season.lastOffseason?.moneyByTeam?.mapValues { it.value.winPermille / 1000f }
            ?: emptyMap()

        // SPEC 7 phase 2, ahead of everything that reads a staff or a scheme.
        // The awards (phase 1) read the season as it finished - see below.
        // The league's clubs first, then the user's: the men he agreed to hire
        // as their clubs let them go, then the front office for any job he
        // left open - so everything after this sees a full staff.
        val carousel = springCarousel(season, rng)
        val staffed = Staffing.settle(carousel.league, season)
        // Then the owners, and then the user's own chair: the man he agreed
        // to hire as his club lets him go, else the owner's first choice.
        val owners = springGms(season, staffed, rng).let { it.copy(league = Staffing.settleGm(it.league, season)) }
        // Last year's unused room joins next year's cap (SPEC 8.1). It is
        // read from the books as the season closed and written before any
        // phase counts money, so every cap check this spring includes it.
        val dynasty = season.copy(league = CapManagement.carryForward(season.league, owners.league))
        val league = dynasty.league

        // The league's schemes, each carrying its scheme-fit tuning, built once.
        val tunedSchemes = SchemeCatalog.all.associate { it.id to it.copy(ratings = league.tuning.ratings) }
        val schemeFor: (TeamId) -> Pair<Scheme, Scheme> = { id ->
            val t = league.team(id)
            tunedSchemes.getValue(t.offenseScheme) to tunedSchemes.getValue(t.defenseScheme)
        }
        fun sideScheme(teamId: TeamId?, position: Position): Scheme {
            val id = teamId ?: league.teams.first().id
            val (off, def) = schemeFor(id)
            return if (position.isOffense) off else def
        }

        // ---- context, fixed for the whole run -----------------------
        val production = Production.index(league.players, dynasty.playerStats, league.tuning.ai)

        val ctx = OffseasonContext(
            dynasty = dynasty,
            oldYear = oldYear,
            newYear = newYear,
            scheme = ::sideScheme,
            schemePair = schemeFor,
            standings = standings,
            winPct = winPct,
            production = production,
        )

        // The season just played joins the careers first, so a man who
        // retires this spring takes his last year with him (SPEC 9.2).
        // Last year's practice squads go back on the street with everyone
        // else; clubs choose again after the cut to 53.
        var state = OffseasonState(
            // Reserve ends with the season: everyone heals over the spring, and
            // every list, window and designation starts again.
            players = com.nflsim.engine.season.PracticeSquads.dissolve(league.players).map { p ->
                val fresh = if (com.nflsim.engine.season.InjuredReserve.onReserve(p)) p.copy(status = PlayerStatus.ACTIVE) else p
                if (fresh.reserveGames == 0 && fresh.returnDesignations == 0 && fresh.returnWindow == null && !fresh.seasonEnding) fresh
                else fresh.copy(reserveGames = 0, returnDesignations = 0, returnWindow = null, seasonEnding = false)
            }.map { p ->
                val line = season.playerStats[p.id.v]
                if (line == null) p
                else p.copy(careerStats = p.careerStats.withSeason(oldYear, p.teamId?.v, line))
            },
            picks = league.picks,
        )

        // SPEC 7 phase 1: the season's hardware, handed out before anyone retires.
        val awards = AwardVoting.honours(
            AwardVoting.decide(season.league, ctx.standings.records, season.playerStats, ctx.oldYear),
            season.league, ctx.standings.records, season.playerStats, season.previousStats,
            previousWinPct, ctx.oldYear,
        )
        // Pro Bowls count toward the fifth-year option's tiers (CBA Article 7).
        val proBowlers = awards.honours.filter { it.tier == 3 }.map { it.player }.toSet()
        state = state.copy(players = state.players.map {
            if (it.id.v in proBowlers) it.copy(proBowls = it.proBowls + 1) else it
        })

        // ---- 1. retirements -----------------------------------------
        state = stepRetirements(ctx, state, rng)

        // ---- 2. development -----------------------------------------
        state = stepDepthChart(ctx, state)

        // Bridge back to the names the rest of this function still uses.
        // Every further extraction shortens this list; when it is empty the
        // run function is a phase loop.
        val depthRank = state.depthRank

        // ---- 3. contracts expire ------------------------------------
        state = stepContractsExpire(ctx, state)

        // ---- 4. get under the cap -----------------------------------
        state = stepCapCompliance(ctx, state, rng)

        val previousTeam = state.previousTeam
        val afterCap = state.players
        val deadMoney = state.deadMoney
        val releases = state.releases

        // ---- 5. what the market can pay -----------------------------
        // Prices are set by the money actually chasing players, not by a
        // fixed curve (ADR-006). Total cap space is what teams have to spend;
        // the free agents who will fill the league's open roster spots are
        // what they are spending it on. A cap-rich offseason with a thin
        // market is expensive, which is exactly how it works in reality.
        //
        // What everyone did last season is what teams actually pay for
        // (ADR-007). Stats are season-scoped and still in hand here; they are
        // cleared when the year rolls over at the end of this function.
        // ---- 5. what the market can pay -----------------------------
        state = stepBuildPricer(ctx, state)

        // ---- 6. what players want -----------------------------------
        state = stepPlayerIntent(ctx, state, rng)

        // ---- contenders buy a star (SPEC 8.4, without picks) --------
        state = stepContenderTrades(ctx, state)

        // ---- 7. every club's season-end review (SPEC 7 phase 4) -------
        state = stepSeasonReview(ctx, state)

        // ---- fifth-year options on first-round rookie deals (CBA) ------
        state = stepFifthYearOptions(ctx, state)

        val pricer = state.requirePricer()
        val wishes = state.wishes
        val trades = state.trades
        val valueCuts = state.valueCuts
        val afterPrune = state.players

        // ---- phase 6: re-signing, which the user's club may decide ----
        return ContractsPause(
            ctx = ctx,
            state = state,
            rng = rng,
            carousel = carousel.copy(league = owners.league, gmChanges = owners.changes),
            awards = awards,
            previousTeam = previousTeam,
            deadMoney = deadMoney,
            releases = releases,
            pricer = pricer,
            wishes = wishes,
            trades = trades,
            valueCuts = valueCuts,
        )
    }

    /** Re-signing, tags and free agency, once the user's club has decided its own. */
    internal fun continueToDraft(pause: ContractsPause, choices: Map<Int, ContractDecision>?): DraftPause =
        continueToFreeAgency(pause, choices).decide(null)

    /**
     * Re-signing and tags, once the user's club has decided its own, and a
     * stop before free agency so it can make its own offers.
     */
    internal fun continueToFreeAgency(pause: ContractsPause, choices: Map<Int, ContractDecision>?): FreeAgencyPause {
        val ctx = pause.ctx
        val rng = pause.rng
        val user = ctx.dynasty.userTeamId
        // With choices, the user's club is the user's: its decisions go in
        // first, and the league's logic skips it. Without, the AI decides for
        // every club, as it always has.
        var state = if (choices == null) pause.state else pause.apply(choices)
        val skip = if (choices == null) null else user
        state = stepReSigning(ctx, state, rng, skip)
        state = stepFranchiseTag(ctx, state, skip)
        if (choices == null) {
            // The front office decided for the user's club, and whoever it
            // let go is let go all the same: he comes back only if willing.
            val letGo = pause.expiring.map { it.player.id.v }.filter { id ->
                state.players.first { it.id.v == id }.teamId == null && id !in state.transitionTags
            }.associateWith { user }
            state = state.copy(letGo = state.letGo + letGo)
        }
        // The user's choices and the AI's leave the same men in a different order, and the
        // market, fill, cut and squads after break ties by it: one order whichever decided.
        state = state.copy(players = state.players.sortedBy { it.id.v })
        return FreeAgencyPause(
            ctx = ctx, state = state, rng = rng, carousel = pause.carousel, awards = pause.awards,
            previousTeam = pause.previousTeam, deadMoney = pause.deadMoney, releases = pause.releases,
            pricer = pause.pricer, wishes = pause.wishes, trades = pause.trades, valueCuts = pause.valueCuts,
        )
    }

    /** Free agency - with the user's own offers, or with null, the league's logic bidding for him. */
    internal fun finishFreeAgency(
        pause: FreeAgencyPause,
        offers: List<FreeAgency.Offer>?,
        matchUpTo: Map<Int, Int> = emptyMap(),
    ): DraftPause {
        val ctx = pause.ctx
        val rng = pause.rng
        // ---- phase 7: free agency -----------------------------------
        val state = stepFreeAgency(
            ctx, pause.state, rng,
            manual = if (offers == null) null else ctx.dynasty.userTeamId,
            offers = offers.orEmpty(),
            matchUpTo = matchUpTo,
        )
        // ---- phase 9: draft -----------------------------------------
        return DraftPause(
            ctx = ctx,
            state = state,
            rng = rng,
            carousel = pause.carousel,
            awards = pause.awards,
            previousTeam = pause.previousTeam,
            deadMoney = pause.deadMoney,
            releases = pause.releases,
            pricer = pause.pricer,
            wishes = pause.wishes,
            trades = pause.trades,
            valueCuts = pause.valueCuts,
        )
    }

    /** The rest of the offseason, once the draft is decided. */
    internal fun finishFromDraft(
        pause: DraftPause,
        userPicks: Map<Int, Int>,
    ): Pair<Dynasty, OffseasonReport> = runToCutdown(pause, userPicks).decide(null)

    /**
     * The draft and training camp (phase 11), then a stop so the user's club
     * can make its own cut to 53. Camp is where the offseason's development
     * happens and where a few men get hurt, so the cut is made on what camp
     * showed - the league's clubs cut on it too.
     */
    internal fun runToCutdown(pause: DraftPause, userPicks: Map<Int, Int>): CutdownPause {
        val (afterDraft, _) = stepDraft(pause.ctx, pause.state, pause.rng, userPicks)
        val user = pause.ctx.dynasty.userTeamId
        val before = afterDraft.players.filter { it.teamId == user }
        val developed = stepDevelopment(pause.ctx, afterDraft, pause.rng)
        val (players, hurt) = TrainingCamp.injuries(developed.players, pause.ctx.league.tuning.injuries,
            pause.rng.split("camp-injuries|${pause.ctx.newYear}"))
        val camp = developed.copy(players = players)
        // Every other club acts on what camp showed; the user's is suggested to him.
        val reported = afterDraft.players.associateBy { it.id.v }
        val decided = CampDecisions.run(campContext(pause, camp, reported), skip = user)
        val state = camp.copy(players = decided.players, deadMoney = decided.deadMoney, picks = decided.picks,
            pickTrades = camp.pickTrades + decided.pickTrades)
        return CutdownPause(pause, state, before, hurt, reported, decided.releases, decided.trades)
    }

    /** What a club judges its camp by: everyone as camp left them, and as they reported. */
    internal fun campContext(pause: DraftPause, state: OffseasonState, reported: Map<Int, Player>): CampDecisions.Context {
        val pricer = state.requirePricer()
        return CampDecisions.Context(
            pause.ctx.league, state.players, reported, pause.ctx.newYear, state.deadMoney, state.picks,
            pause.ctx.scheme, { p, sch -> pricer.annual(p, sch, pause.ctx.newYear) },
        )
    }

    /**
     * Camp and the turn of the year: with [cut], the user's own releases and
     * signings go in and the league's fill and cut skip his club; with null,
     * the front office fills and cuts for him as it does for every club.
     */
    internal fun finishFromCutdown(
        cutdown: CutdownPause,
        cut: CutdownPause.Cut?,
    ): Pair<Dynasty, OffseasonReport> {
        val pause = cutdown.draft
        val ctx = pause.ctx
        val campHurt = cutdown.campInjuries.associate { it.player to it.gamesOut }
        // Left to the front office, the user's club makes its camp moves as every club did.
        val planned = if (cut == null) cutdown.withCampPlan() else cutdown
        var state = if (cut == null) planned.state else cutdown.apply(cut)
        val skip = if (cut == null) null else ctx.dynasty.userTeamId
        val rng = pause.rng
        val carousel = pause.carousel
        val awards = pause.awards
        val previousTeam = pause.previousTeam
        val deadMoney = pause.deadMoney
        val releases = pause.releases
        val pricer = pause.pricer
        val wishes = pause.wishes
        val trades = pause.trades + planned.campTrades
        val valueCuts = pause.valueCuts + planned.campReleases
        val dynasty = ctx.dynasty
        val league = ctx.league
        val newYear = ctx.newYear
        val winPct = ctx.winPct
        val extendedSignings = state.extensionSignings
        val draft = state.draft!!
        val auction = state.auction!!

        // ---- phase 10: undrafted free agents ------------------------
        // Camp's long injuries go on their lists first, so the fill sees the holes they leave.
        state = stepCutdownReserve(ctx, state, cutdown.campInjuries, if (cut == null) null else ctx.dynasty.userTeamId, cut)
        state = stepFillRosters(ctx, state, rng, skip)
        // ---- phase 11: OTAs and camp --------------------------------
        // A roster within 53 is left as it is, so the user's own cut stands.
        // A man traded at camp - by the league's clubs or the user's - is not then cut by the club that got him.
        state = stepRosterLimit(ctx, state, campHurt, arrived = planned.campTrades.map { it.player }.toSet())
        state = stepCutdownCompliance(ctx, state, rng)
        state = stepPracticeSquads(ctx, state, rng)
        state = stepResolveUnsigned(ctx, state, rng)
        // Development happened at camp, before the cut (runToCutdown).
        val developments = state.developments
        val deltaSum = state.deltaSum
        val deltaCount = state.deltaCount
        val ageSum = state.ageSum
        val ageCount = state.ageCount
        val retirements = state.retirements
        val gapSignings = state.gapSignings
        val signings = extendedSignings + state.preMarketSignings + auction.signings + gapSignings
        val survivors = state.players

        // ---- 14. rebuild --------------------------------------------
        val byTeam = survivors.filter { it.teamId != null }.groupBy { it.teamId!! }
        val teams: List<Team> = league.teams.map { t ->
            t.copy(
                roster = (byTeam[t.id] ?: emptyList()).map { it.id },
                practiceSquad = state.practiceSquads[t.id].orEmpty(),
                returnDesignations = 0,
                depthPins = t.depthPins.keepOnly((byTeam[t.id] ?: emptyList()).map { it.id.v }.toSet()),
                finances = t.finances.copy(
                    salaryCap = CapManagement.capFor(newYear),
                    // Dead money is carried forward: a cut you make this year
                    // is still on the books next year, which is what makes a
                    // bad contract hurt for seasons rather than one afternoon.
                    deadMoney = (state.deadMoney[t.id.v] ?: 0) / 2,
                ),
            )
        }
        // Clubs that lost more free agents than they signed are paid back in
        // next year's draft (pro football compensatory picks).
        val compensation = Picks.compensatory(
            auction.signings, previousTeam, CapManagement.capFor(newYear), newYear + 1)
        val newLeague = league.copy(
            // A new season starts healthy: injuries heal and wear wears off.
            year = newYear, teams = teams,
            transactions = league.transactions + springWire(
                // Review releases carry their reason; camp and upgrade cuts in valueCuts don't, and stay off as before.
                newYear, retirements, trades, state.releases + valueCuts.filter { it.reason.isNotBlank() },
                signings, draft.picks, survivors),
            history = league.history.copy(
                seasons = league.history.seasons.filterNot { it.year == ctx.oldYear } + SeasonRecord(
                    year = ctx.oldYear,
                    champion = dynasty.champion,
                    standings = ctx.league.teams.map { ctx.standings.record(it.id) },
                    awards = awards,
                    leaders = com.nflsim.engine.season.SeasonLeaders.of(dynasty.playerStats, league),
                ),
                retired = league.history.retired + state.retiredCareers,
            ).let { withRetirements ->
                // The vote runs on the history as it now stands, so a man who
                // retired this spring waits his years like everybody else.
                withRetirements.copy(
                    hallOfFame = withRetirements.hallOfFame +
                        HallOfFame.induct(withRetirements, newYear, league.tuning.honours),
                )
            // Box scores: full for the last five seasons played (SPEC 9.2).
            }.compressedFor(ctx.oldYear),
            // A new season starts healthy, fresh, and nobody hot or cold - but
            // a man hurt in camp is still hurt: camp is this season's.
            players = survivors.map {
                val camp = campHurt[it.id.v] ?: 0
                if (it.injuryWeeks == camp && it.wear == 0 && it.form == 0 &&
                    it.demand == com.nflsim.engine.model.DemandState.NONE && it.demandFloor == 0) it
                else it.copy(
                    injuryWeeks = camp, wear = 0, form = 0,
                    demand = com.nflsim.engine.model.DemandState.NONE, demandFloor = 0,
                )
            },
            picks = Picks.rollOver(state.picks + compensation, league.teams.map { it.id }, newYear),
        )

        val schedule = ScheduleGenerator.generate(
            newLeague, newYear, rng.split("schedule|$newYear"))

        // How much room the league has left. A cap that never binds is a
        // number on a screen, and the only way to know is to look.
        val finalRosters = survivors.filter { it.teamId != null }.groupBy { it.teamId!! }
        val capSpace = league.teams.map { t ->
            CapManagement.spaceFor(
                finalRosters[t.id] ?: emptyList(), newYear, (state.deadMoney[t.id.v] ?: 0) / 2,
                carryover = t.finances.carryover)
        }

        // Every contract big enough to be worth cutting, against what the
        // player is actually worth now.
        val bigContracts = survivors
            .filter { it.teamId != null && it.capHit(newYear) > 6_000 }
            .map { p ->
                val worth = pricer.annual(p, ctx.scheme(p.teamId, p.position), newYear)
                p.teamId!!.v to p.capHit(newYear).toFloat() / worth.coerceAtLeast(1)
            }
        val overpayRatios = bigContracts.map { it.second }

        // The same books per club, so a front office's habits can be read off
        // what it signed rather than guessed from a league-wide average.
        val bigByTeam = bigContracts.groupBy({ it.first }, { it.second })
        val ageById = survivors.associate { it.id.v to it.age(newYear) }
        val moneyByTeam = league.teams.associate { t ->
            val id = t.id.v
            val fa = auction.signings.filter { it.team == id }
            val vets = fa.filter { (ageById[it.player] ?: 0) >= league.tuning.ai.valueAgeCliff }
            val kept = extendedSignings.filter { it.team == id }
            val big = bigByTeam[id] ?: emptyList()
            id to TeamMoney(
                faPaid = fa.sumOf { it.value },
                faMarket = fa.sumOf { it.market },
                keptPaid = kept.sumOf { it.value },
                keptMarket = kept.sumOf { it.market },
                keptCount = kept.size,
                bigContracts = big.size,
                overpaid = big.count { it > 1.5f },
                deadMoney = state.deadMoney[id] ?: 0,
                casualties = (releases + valueCuts).count { it.team == id },
                rosterAgeSum = (finalRosters[t.id] ?: emptyList()).sumOf { it.age(newYear) },
                rosterSize = (finalRosters[t.id] ?: emptyList()).size,
                vetSigned = vets.size,
                vetPaid = vets.sumOf { it.value },
                vetMarket = vets.sumOf { it.market },
                winPermille = (winPct(t.id) * 1000).toInt(),
                starsBought = trades.count { it.to == id && it.reason == ContenderTrades.STAR_REASON },
            )
        }

        val report = OffseasonReport(
            awards = awards,
            tags = state.tags,
            transitionKept = state.transitionKept,
            coachingChanges = carousel.changes,
            gmChanges = carousel.gmChanges,
            promotions = carousel.promotions,
            coachRetirements = carousel.retirements,
            year = newYear,
            retirementCount = retirements.size,
            retirements = retirements.sortedByDescending { it.overall }.take(20),
            risers = developments.filter { it.delta > 0 }.sortedByDescending { it.delta }.take(15),
            fallers = developments.filter { it.delta < 0 }.sortedBy { it.delta }.take(15),
            draftPicks = draft.picks.take(32),
            signings = signings.sortedByDescending { it.value }.take(20),
            signingCount = signings.size,
            auctionCount = auction.signings.size,
            // Measured over every auction signing, not the twenty the news
            // screen keeps. Computing a statistic from a list truncated for
            // display is how "free agents signed" read exactly 20 every year.
            auctionOverpay = auction.signings
                .filter { it.market > 0 }
                .let { all ->
                    if (all.isEmpty()) 0f
                    else all.sumOf { it.value.toDouble() }
                        .div(all.sumOf { it.market.toDouble() }).toFloat()
                },
            auctionContested = auction.signings.count { it.suitors > 1 },
            meanCapSpace = capSpace.average().toInt(),
            teamsTightOnCap = capSpace.count { it < 10_000 },
            capSpaceByTeam = league.teams.zip(capSpace).associate { (t, s) -> t.id.v to s },
            releases = (releases + valueCuts + auction.upgradeCuts)
                .sortedByDescending { it.overall }.take(20),
            capCasualties = releases.size + valueCuts.size,
            upgradeCount = auction.upgradeCuts.size,
            moneyByTeam = moneyByTeam,
            cutdownCount = state.cutdownCount,
            cutdownFresh = state.cutdownFresh,
            cutdownDeadMoney = state.cutdownDeadMoney,
            starTrades = trades.count { it.reason == ContenderTrades.STAR_REASON },
            shopTrades = trades.count { it.reason == TradeBlock.REASON },
            reviewReleases = valueCuts.count { it.reason.isNotBlank() },
            youngTraded = trades.count { it.reason == ContenderTrades.YOUNG_REASON },
            optionsExercised = state.optionsExercised,
            optionsDeclined = state.optionsDeclined,
            pickTrades = state.pickTrades,
            wishes = wishes.sortedByDescending { it.overall }.take(25),
            tradeRequests = wishes.count { it.intent == Intent.TRADE_REQUEST },
            trades = trades.sortedByDescending { it.overall }.take(15),
            extensionCount = extendedSignings.size,
            extensionSpend = extendedSignings.sumOf { it.value },
            auctionSpend = auction.signings.sumOf { it.value },
            fillSpend = gapSignings.sumOf { it.value },
            underContract = state.underContract / League.TEAM_COUNT,
            overpaidBy30 = overpayRatios.count { it > 1.3f },
            overpaidBy50 = overpayRatios.count { it > 1.5f },
            overpaidBy70 = overpayRatios.count { it > 1.7f },
            retiredMean = retirements.map { it.overall }.averageOrZero(),
            draftedCount = draft.drafted.size,
            draftedStarters = draft.drafted.values.count {
                overall(it, ctx.scheme(it.teamId, it.position)) >= 70
            },
            draftedMean = draft.drafted.values
                .map { overall(it, ctx.scheme(it.teamId, it.position)) }.averageOrZero(),
            developmentNet = if (deltaCount == 0) 0f else deltaSum.toFloat() / deltaCount,
            developmentByAge = ageSum.mapValues { (k, v) -> v.toFloat() / (ageCount[k] ?: 1) },
            developmentByTeam = state.teamDeltaSum.mapValues { (k, v) ->
                v.toFloat() / (state.teamDeltaCount[k] ?: 1)
            },
            youngDevelopmentByTeam = state.teamYoungSum.mapValues { (k, v) ->
                v.toFloat() / (state.teamYoungCount[k] ?: 1)
            },
            yourPicks = draft.picks.filter { it.team == dynasty.userTeam },
        )

        // Camp: who stays away from it until he is paid (SPEC 10.4).
        val camp = com.nflsim.engine.season.ContractDisputes.atCamp(
            newLeague, dynasty.userTeamId,
            wishes.filter { it.intent == Intent.WANTS_PAYING }.map { it.player }.toSet(),
            dynasty.playerStats, rng.split("holdouts|$newYear"))
        val next = dynasty.copy(
            league = camp.league,
            year = newYear,
            schedule = schedule,
            week = 1,
            phase = DynastyPhase.REGULAR_SEASON,
            results = emptyList(),
            playerStats = emptyMap(),
            previousStats = dynasty.playerStats,
            // Last year's headlines are not what a league remembers; camp's are this year's.
            news = camp.news,
            playoffs = emptyList(),
            champion = null,
            lastGame = null,
            // The spring's agreements are kept or broken by now: a stale one
            // would hold a job the user had already filled.
            pendingHires = emptyList(),
            pendingGm = null,
        )
        return next to report
    }

    // ---- extracted steps ---------------------------------------------

    /**
     * Where everyone sits on the depth chart, which is how playing time is
     * inferred.
     *
     * Depth rank, not statistics. Inferring playing time from a stat line
     * gives every offensive lineman zero snaps, so linemen never developed
     * and the whole league's average slid a third of a point a year.
     *
     * Ranked before anyone moves, so it describes the roster as the season
     * ended - which is the roster the snaps were actually taken on.
     */
    private fun stepDepthChart(
        ctx: OffseasonContext,
        state: OffseasonState,
    ): OffseasonState {
        val depthRank: Map<Int, Int> = state.players
            .filter { it.teamId != null }
            .groupBy { it.teamId!! to it.position }
            .flatMap { (key, group) ->
                // The club's own pins count: a starter it chose gets starter's snaps.
                com.nflsim.engine.model.DepthPins.ordered(
                    group, ctx.league.team(key.first).depthPins.order[key.second].orEmpty(),
                ) { overall(it, ctx.scheme(key.first, key.second)) }
                    .mapIndexed { rank, p -> p.id.v to rank }
            }
            .toMap()
        return state.copy(depthRank = depthRank)
    }

    /**
     * The cut's reserve lists (season.InjuredReserve): every club's staff puts
     * camp's long injuries on PUP, NFI or injured reserve - [user]'s club, when
     * he has made his own cut, as [cut] says. Off the 53 from here on.
     */
    private fun stepCutdownReserve(
        ctx: OffseasonContext,
        state: OffseasonState,
        hurt: List<TrainingCamp.CampInjury>,
        user: TeamId?,
        cut: CutdownPause.Cut?,
    ): OffseasonState {
        val kinds = hurt.associate { it.player to it.kind }
        // Camp's injuries alone: last season's heal over the spring (the rebuild below), so a
        // man still counting weeks from one is not hurt at the cut. Judged by what camp cost him.
        val games = hurt.associate { it.player to it.gamesOut }
        val byTeam = state.players
            .filter { it.teamId != null && it.status == PlayerStatus.ACTIVE && it.id.v in games }
            .map { it.copy(injuryWeeks = games.getValue(it.id.v)) }
            .groupBy { it.teamId!! }
        val places = mutableMapOf<Int, com.nflsim.engine.season.InjuredReserve.AtCut>()
        ctx.league.teams.forEach { team ->
            val men = byTeam[team.id].orEmpty()
            if (team.id == user) {
                val mine = men.associateBy { it.id.v }
                cut?.reserve?.forEach { (id, at) ->
                    val p = mine[id] ?: return@forEach
                    if (com.nflsim.engine.season.InjuredReserve.atCutRefusal(p, kinds[id], at) == null) places[id] = at
                }
                return@forEach
            }
            places += com.nflsim.engine.season.InjuredReserve.staffAtCut(men, kinds) { p ->
                rosterValue(p, ctx.scheme(team.id, p.position), ctx.newYear, team.gm.winNowVsFuture, ctx.league.tuning.ai)
            }
        }
        // At most two of injured reserve's may come back, whoever chose them.
        val back = places.filterValues { it.list == PlayerStatus.IR && it.returnable }.keys
            .groupBy { id -> state.players.first { it.id.v == id }.teamId }
            .values.flatMap { it.drop(com.nflsim.engine.season.InjuredReserve.CUTDOWN_RETURNS) }
        back.forEach { places[it] = places.getValue(it).copy(returnable = false) }
        return state.copy(players = com.nflsim.engine.season.InjuredReserve.placeAtCut(state.players, places))
    }

    /** SPEC 7 phase 10. Whatever the market left unfilled, at the minimum. */
    private fun stepFillRosters(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
        skip: TeamId? = null,
    ): OffseasonState {
        val (players, signings) = fillRosters(
            league = ctx.league,
            players = state.players,
            year = ctx.newYear,
            deadMoney = state.deadMoney,
            scheme = ctx.scheme,
            pricer = state.requirePricer(),
            rng = rng.split("fa|${ctx.newYear}"),
            skip = skip,
            letGo = state.letGo,
        )
        return state.copy(
            players = players,
            gapSignings = state.gapSignings + signings,
        )
    }

    /** Part of SPEC 7 phase 11. Every roster down to 53. */
    private fun stepRosterLimit(
        ctx: OffseasonContext,
        state: OffseasonState,
        /** Games camp's injuries will cost each man hurt there: cutting one owes a settlement. */
        hurt: Map<Int, Int> = emptyMap(),
        /** Men traded to their club at camp: it does not cut the man it has just traded for. */
        arrived: Set<Int> = emptySet(),
    ): OffseasonState {
        val after = enforceRosterLimit(ctx.league, state.players, ctx.newYear, ctx.scheme, hurt, arrived)
        fun owed(p: Player) = (p.contract?.deadCap(ctx.newYear)?.thisYear ?: 0) +
            com.nflsim.engine.season.InjuredReserve.settlement(p, ctx.newYear, gamesOut = hurt[p.id.v] ?: 0)
        // A cut at the 53 is still a release: the unamortised bonus and the
        // guaranteed base follow the player onto the books (SPEC 8.1).
        val before = state.players.filter { it.teamId != null }.associateBy { it.id.v }
        val cut = after.filter { it.teamId == null && it.id.v in before }.map { before.getValue(it.id.v) }
        val dead = state.deadMoney.toMutableMap()
        cut.forEach { p ->
            val team = p.teamId!!.v
            dead[team] = (dead[team] ?: 0) + owed(p)
        }
        return state.copy(
            players = after,
            deadMoney = dead,
            cutdownCount = cut.size,
            cutdownDeadMoney = cut.sumOf(::owed),
            cutdownFresh = cut.count { it.contract?.signedYear == ctx.newYear },
        )
    }

    /**
     * The spring on the wire (SPEC 4.7), in the order it happened. The cut
     * to 53 and the practice squads are left off: a thousand camp bodies a
     * year would bury the moves anyone reads the wire for.
     */
    private fun springWire(
        year: Int,
        retirements: List<Retirement>,
        trades: List<TradeMove>,
        releases: List<Release>,
        signings: List<Signing>,
        picks: List<DraftPick>,
        players: List<Player>,
    ): List<com.nflsim.engine.model.Transaction> {
        val byId = players.associateBy { it.id.v }
        fun line(kind: com.nflsim.engine.model.TransactionKind, team: Int, player: Int, name: String,
                 position: String, amount: Int = 0, years: Int = 0, other: Int = 0) =
            com.nflsim.engine.model.Transaction(year, 0, kind, team, player, name, position, amount, years, other)
        return retirements.map { line(com.nflsim.engine.model.TransactionKind.RETIRED, 0, it.player, it.name, it.position) } +
            trades.map { line(com.nflsim.engine.model.TransactionKind.TRADED, it.to, it.player, it.name, it.position, other = it.from) } +
            releases.map { line(com.nflsim.engine.model.TransactionKind.RELEASED, it.team, it.player, it.name, it.position, amount = it.deadMoney) } +
            signings.map { line(com.nflsim.engine.model.TransactionKind.SIGNED, it.team, it.player, it.name, it.position, amount = it.value, years = it.years) } +
            picks.mapNotNull { pick ->
                byId[pick.player]?.let { p ->
                    line(com.nflsim.engine.model.TransactionKind.DRAFTED, pick.team, pick.player, p.name, p.position.label,
                        amount = pick.overallPick, years = pick.round)
                }
            }
    }

    /**
     * Part of SPEC 7 phase 11. Legal on cut-down day as well as in March.
     *
     * Free agency leaves every club under the cap; the draft's rookie deals
     * and the minimum men signed to fill the template then pushed five to
     * nine clubs a year back over it, some by $30M, and nothing looked again.
     * A club that starts the season over the cap cannot sign anybody when a
     * man goes on reserve. The check is against the dead money the season
     * will carry, which is what the club is held to from here.
     */
    private fun stepCutdownCompliance(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {
        val carried = ctx.league.teams.associate { it.id.v to (state.deadMoney[it.id.v] ?: 0) / 2 }
        val (players, dead, releases) = CapManagement.enforce(
            ctx.league, state.players, ctx.newYear, ctx.scheme,
            rng.split("cutdown-cap|${ctx.newYear}"), deadMoney = carried,
            // In late August every club restructures what it must, whatever
            // its habits in March: the alternative is not fielding a team.
            restructures = ctx.league.tuning.ai.cutdownRestructures)
        // Only what this pass added is new; the books keep their own figure.
        val deadMoney = ctx.league.teams.associate { t ->
            val id = t.id.v
            id to (state.deadMoney[id] ?: 0) + ((dead[id] ?: 0) - carried.getValue(id))
        }
        return state.copy(
            players = players,
            deadMoney = deadMoney,
            releases = state.releases + releases,
        )
    }

    /** Part of SPEC 7 phase 11. Sixteen per club from whoever the cut left. */
    private fun stepPracticeSquads(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {
        val (players, squads) = com.nflsim.engine.season.PracticeSquads.fill(
            ctx.league.teams.map { it.copy(practiceSquad = emptyList()) },
            state.players, ctx.newYear, ctx.league.tuning,
            rng.split("practice-squads|${ctx.newYear}"))
        return state.copy(players = players, practiceSquads = squads)
    }

    /** Part of SPEC 7 phase 11. A phone that stops ringing in August. */
    private fun stepResolveUnsigned(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {
        val (survivors, washedOut) = resolveUnsigned(
            state.players, ctx.newYear, ctx.scheme,
            rng.split("waiver|${ctx.newYear}"), ctx.league.tuning.ai)
        return state.copy(
            players = survivors,
            retirements = state.retirements + washedOut,
        )
    }

    /** SPEC 7 phase 6. First call on your own pending free agents. */
    private fun stepReSigning(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
        skip: TeamId? = null,
    ): OffseasonState {
        val result = Extensions.run(
            league = ctx.league,
            players = state.players,
            previousTeam = state.previousTeam,
            year = ctx.newYear,
            deadMoney = state.deadMoney,
            scheme = ctx.scheme,
            pricer = state.requirePricer(),
            rng = rng.split("extend|${ctx.newYear}"),
            skip = skip,
        )
        // A new deal ends a run of tags; the CBA escalates consecutive ones only.
        val kept = result.signings.map { it.player }.toSet()
        return state.copy(
            players = result.players.map { if (it.id.v in kept) it.copy(timesTagged = 0) else it },
            extensionSignings = state.extensionSignings + result.signings,
        )
    }

    /** SPEC 7 phase 9. Seven rounds, worst record picking first. */
    private fun stepDraft(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
        /** A club's own picks, by overall number (SPEC 8.5's draft room). */
        userPicks: Map<Int, Int> = emptyMap(),
        /** Stop before a slot and hand back the board, for a club about to pick. */
        stopBefore: ((Int, TeamId) -> Boolean)? = null,
    ): Pair<OffseasonState, DraftRunner.Result> {
        val nextId = (state.players.maxOfOrNull { it.id.v } ?: 0) + 1
        val prospects = SyntheticDraftClass.generate(
            ctx.newYear, nextId, rng.split("draft|${ctx.newYear}"), ctx.league.tuning)
        // The pro football's order, each slot used by whoever owns that pick (SPEC 8.4).
        // A pick the league has no record of stays with the club it came from.
        val order = Picks.draftOrder(
            ctx.league.teams.map { it.id },
            { id -> ctx.standings.record(id).winPct },
            ctx.dynasty.results,
            ctx.dynasty.playoffs,
        )
        val owners = Picks.owners(state.picks, ctx.newYear)
        // Compensatory picks go at the end of their round, most valuable first.
        val comp = state.picks.filter { it.year == ctx.newYear && it.compensatory }
        val slots = (1..DraftRunner.ROUNDS).flatMap { round ->
            order.map { original -> round to (owners[round to original.v]?.let { TeamId(it) } ?: original) } +
                comp.filter { it.round == round }.sortedBy { it.compOrder }.map { round to TeamId(it.owner) }
        }
        val rosterNow = state.players.filter { it.teamId != null }.groupBy { it.teamId!! }
        val needBar = TeamNeeds.bar(rosterNow, ctx.league.tuning.needs) { id, pos -> ctx.scheme(id, pos) }
        // Who each slot originally belonged to, for the record of any trade up.
        val slotOriginal = (1..DraftRunner.ROUNDS).flatMap { round ->
            order.map { it.v } + comp.filter { it.round == round }.sortedBy { it.compOrder }.map { it.original }
        }
        val held = state.picks.toMutableList()
        val draftTrades = mutableListOf<PickTrade>()
        val draft = DraftRunner.run(
            slots = slots,
            prospects = prospects,
            schemeFor = { id -> ctx.schemePair(id).first },
            needsFor = { id ->
                TeamNeeds.assess(
                    rosterNow[id] ?: emptyList(),
                    { pos -> ctx.scheme(id, pos) },
                    ctx.newYear,
                    needBar, ctx.league.tuning.needs)
            },
            year = ctx.newYear,
            rng = rng.split("picks|${ctx.newYear}"),
            depthFor = { id -> (rosterNow[id] ?: emptyList()).groupingBy { it.position }.eachCount() },
            // A club watches the positions it told its scouts to watch. A club
            // that has not said - every AI club - points them at its two
            // biggest needs, which is what a scouting department would do.
            scouting = { id ->
                val club = ctx.league.team(id)
                val focus = club.scoutingFocus.ifEmpty {
                    TeamNeeds.assess(
                        rosterNow[id] ?: emptyList(),
                        { pos -> ctx.scheme(id, pos) },
                        ctx.newYear,
                        needBar, ctx.league.tuning.needs)
                        .entries.sortedByDescending { it.value }.take(2).map { it.key }.toSet()
                }
                com.nflsim.engine.ratings.Scouting.department(club, ctx.league) to focus
            },
            aggression = { id -> ctx.league.teams.first { it.id == id }.gm.aggression },
            tradeUp = { buyer, seller, from, to, later ->
                // The chart price of the move, chart as-is with no timeline
                // tilt, paid in the cheapest one or two later picks that cover
                // it: this draft's at their slots, future ones by PickValue.
                val tt = ctx.league.tuning.trades
                val gap = (PickValue.points(to + 1, tt) - PickValue.points(from + 1, tt)) / tt.pointsPerValue
                val pieces = later.map { k -> Triple<PickAsset?, Int?, Float>(null, k, PickValue.points(k + 1, tt) / tt.pointsPerValue) } +
                    held.filter { it.owner == buyer.v && it.year > ctx.newYear }
                        .map { Triple<PickAsset?, Int?, Float>(it, null, PickValue.value(it, ctx.newYear, order, 0.5f, tt)) }
                val pay = (pieces.map { listOf(it) } +
                    pieces.indices.flatMap { x -> (x + 1 until pieces.size).map { y -> listOf(pieces[x], pieces[y]) } })
                    .filter { pkg -> pkg.sumOf { it.third.toDouble() } >= gap }
                    .minByOrNull { pkg -> pkg.sumOf { it.third.toDouble() } }
                pay?.forEach { (pick, k, _) ->
                    if (pick != null) {
                        held[held.indexOf(pick)] = pick.copy(owner = seller.v)
                        draftTrades += PickTrade(pick.year, pick.round, pick.original, buyer.v, seller.v, DraftRunner.TRADE_UP_REASON)
                    }
                    if (k != null) {
                        draftTrades += PickTrade(ctx.newYear, slots[k].first, slotOriginal[k], buyer.v, seller.v, DraftRunner.TRADE_UP_REASON)
                    }
                }
                if (pay != null) {
                    draftTrades += PickTrade(ctx.newYear, 1, slotOriginal[to], seller.v, buyer.v, DraftRunner.TRADE_UP_REASON)
                    draftTrades += PickTrade(ctx.newYear, 1, slotOriginal[from], buyer.v, seller.v, DraftRunner.TRADE_UP_REASON)
                }
                pay?.mapNotNull { it.second }
            }, ai = ctx.league.tuning.ai, scoutingTuning = ctx.league.tuning.scouting,
            userPick = { overall, _ -> userPicks[overall] },
            stopBefore = stopBefore,
        )
        // A draft that stopped early has decided nothing yet.
        if (draft.stoppedAt != null) return state to draft
        val undrafted = draft.undrafted.map {
            it.copy(teamId = null, contract = null, status = PlayerStatus.FREE_AGENT)
        }
        return state.copy(
            players = state.players + draft.drafted.values + undrafted,
            draft = draft.copy(picks = draft.picks.map { pick ->
                pick.copy(original = slotOriginal.getOrElse(pick.overallPick - 1) { pick.team })
            }),
            picks = held,
            pickTrades = state.pickTrades + draftTrades,
        ) to draft
    }

    /**
     * The offseason, stopped on the doorstep of the draft. Holds the phases
     * already run, in memory only, and can show a club the board or finish
     * the year with the club's own picks in it.
     */
    class DraftPause internal constructor(
        internal val ctx: OffseasonContext,
        internal val state: OffseasonState,
        internal val rng: Rng,
        internal val carousel: CoachingCarousel.Result,
        internal val awards: Awards,
        internal val previousTeam: Map<Int, TeamId>,
        internal val deadMoney: Map<Int, Int>,
        internal val releases: List<Release>,
        internal val pricer: MarketValue.Pricer,
        internal val wishes: List<Wish>,
        internal val trades: List<TradeMove>,
        internal val valueCuts: List<Release>,
    ) {
        val year: Int get() = ctx.newYear

        /** Everyone as free agency left them, by player id. */
        val signedPlayers: Map<Int, Player> by lazy { state.players.associateBy { it.id.v } }

        /** The draft class, by player id, for naming a pick after it is made. */
        val prospectsById: Map<Int, Player> by lazy {
            SyntheticDraftClass.generate(
                ctx.newYear,
                (state.players.maxOfOrNull { it.id.v } ?: 0) + 1,
                rng.split("draft|${ctx.newYear}"),
                ctx.league.tuning,
            ).associateBy { it.id.v }
        }

        /**
         * The draft as it stands when [team] comes to the clock, with the
         * club's earlier picks in [userPicks] already made. Runs the draft
         * from the top every time, which costs nothing anyone can feel and
         * keeps the board honest about trades up.
         */
        fun boardFor(team: TeamId, userPicks: Map<Int, Int> = emptyMap()): DraftRunner.Result =
            stepDraft(
                ctx, state, rng, userPicks,
                // Stop at a slot this club holds and has not decided yet.
                stopBefore = { overall, onTheClock -> onTheClock == team && overall !in userPicks },
            ).second

        /**
         * The GM's pick for [team]: its slot on the clock made the way the
         * league's GMs draft - the board as its scouts read it, its needs and
         * its scheme - or, with [all], every pick it has left. [userPicks]
         * with those added, each the man the GM took.
         */
        fun gmPicks(team: TeamId, userPicks: Map<Int, Int>, all: Boolean = false): Map<Int, Int> {
            val current = boardFor(team, userPicks).stoppedAt ?: return userPicks
            val run = stepDraft(
                ctx, state, rng, userPicks,
                // Stop at this club's next undecided slot past the one it is handing over, unless it hands them all.
                stopBefore = { overall, onTheClock ->
                    onTheClock == team && overall !in userPicks && !all && overall != current
                },
            ).second
            val made = run.picks.filter { it.team == team.v && it.overallPick !in userPicks && (all || it.overallPick == current) }
            return userPicks + made.associate { it.overallPick to it.player }
        }

        /** The league's boards: each prospect's consensus rank, 1 the best, as the draft's grades read it. */
        val consensus: Map<Int, Int> by lazy {
            DraftGrades.consensus(prospectsById.values.toList(), ctx.league.tuning.ai, ctx.league.tuning.scouting)
        }

        /** The class's combine (Combine), the same numbers for every club. */
        val combine: Map<Int, Combine.Workout> by lazy {
            Combine.of(prospectsById.values.toList(), consensus, ctx.league.seed, ctx.newYear)
        }

        /** The user's club's interview of [playerId] (DraftInterview), or null if he is not in the class. */
        fun interview(playerId: Int): DraftInterview.Result? {
            val p = prospectsById[playerId] ?: return null
            val team = ctx.league.team(ctx.dynasty.userTeamId)
            val fit = com.nflsim.engine.ratings.schemeFit(p, ctx.scheme(team.id, p.position))
            return DraftInterview.of(p, team.id.v, ctx.league.coach(team.staff.headCoach), fit, ctx.league.seed, ctx.newYear)
        }

        /** [pick] as draft night hears it (DraftCommentary), with its [grade]. */
        fun call(pick: DraftPick, grade: DraftGrades.Grade?): com.nflsim.engine.narrative.DraftCommentary.Call? {
            val p = prospectsById[pick.player] ?: return null
            val club = ctx.league.teams.firstOrNull { it.id.v == pick.team } ?: return null
            val from = pick.original.takeIf { it != 0 && it != pick.team }
                ?.let { o -> ctx.league.teams.firstOrNull { it.id.v == o } }
            return com.nflsim.engine.narrative.DraftCommentary.call(ctx.league.seed, ctx.newYear, pick, p, club, from, grade)
        }

        /** The draft run to the end, and then the rest of the offseason. */
        fun finish(userPicks: Map<Int, Int> = emptyMap()): Pair<Dynasty, OffseasonReport> =
            finishFromDraft(this, userPicks)

        /** The draft done, and a stop before camp for the user's own cut to 53. */
        fun toCutdown(userPicks: Map<Int, Int> = emptyMap()): CutdownPause = runToCutdown(this, userPicks)

        /**
         * What a trade at the draft room reads (SPEC 8.4): everyone as free
         * agency left them, the picks with this year's placed by the order the
         * draft will use, and the offseason's roster limit.
         */
        val tradeBook: com.nflsim.engine.season.TradeDesk.Book get() = com.nflsim.engine.season.TradeDesk.Book(
            league = ctx.league,
            players = state.players,
            picks = state.picks,
            deadMoney = state.deadMoney,
            year = ctx.newYear,
            draftYear = ctx.newYear,
            order = Picks.draftOrder(ctx.league.teams.map { it.id }, { id -> ctx.standings.record(id).winPct },
                ctx.dynasty.results, ctx.dynasty.playoffs),
            rosterLimit = OFFSEASON_ROSTER_LIMIT,
            scheme = { team, pos -> ctx.scheme(team, pos) },
        )

        /**
         * The draft room with the user's trade made, or null if the other club
         * says no. Made before the draft opens: a pick traded after the user
         * has used his would be a pick already made.
         */
        fun trade(proposal: com.nflsim.engine.season.TradeDesk.Proposal): DraftPause? {
            val made = com.nflsim.engine.season.TradeDesk.make(tradeBook, ctx.dynasty.userTeamId, proposal, week = 0)
                ?: return null
            return DraftPause(
                ctx,
                state.copy(players = made.book.players, picks = made.book.picks, deadMoney = made.book.deadMoney,
                    pickTrades = state.pickTrades + made.pickTrades),
                rng, carousel, awards, previousTeam, made.book.deadMoney, releases, pricer, wishes,
                trades + made.moves, valueCuts,
            )
        }
    }

    /** A club's roster limit out of season: pro football's 90. */
    const val OFFSEASON_ROSTER_LIMIT = 90

    /**
     * Who led the league, kept by name: a leader who retires this spring is
     * gone from the league but not from the record of the year.
     */
    /** SPEC 7 phase 5. One tag a club, on a player it could not keep (2020 CBA). */
    private fun stepFranchiseTag(ctx: OffseasonContext, state: OffseasonState, skip: TeamId? = null): OffseasonState {
        val result = FranchiseTag.run(ctx.league, state.players, state.previousTeam, state.deadMoney,
            ctx.scheme, state.requirePricer(), ctx.newYear, skip)
        // Added to, not replaced: the user's own tag may already be in.
        return state.copy(
            players = result.players,
            tags = state.tags + result.tags,
            transitionTags = state.transitionTags + result.rightToMatch,
        )
    }

    /** SPEC 7 phase 7. Ten days of bidding; teams overpay, and that is the point. */
    private fun stepFreeAgency(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
        manual: TeamId? = null,
        offers: List<FreeAgency.Offer> = emptyList(),
        matchUpTo: Map<Int, Int> = emptyMap(),
    ): OffseasonState {
        val auction = FreeAgency.run(
            league = ctx.league,
            players = state.players,
            year = ctx.newYear,
            deadMoney = state.deadMoney,
            scheme = ctx.scheme,
            pricer = state.requirePricer(),
            winPct = ctx.winPct,
            rng = rng.split("auction|${ctx.newYear}"),
            previousTeam = state.previousTeam,
            rightToMatch = state.transitionTags,
            manual = manual,
            offers = offers,
            letGo = state.letGo,
            matchUpTo = matchUpTo,
        )
        // A transition-tagged player nobody signed plays on the tender.
        val tenders = state.tags.filter { it.kind == FranchiseTag.TRANSITION }.associateBy { it.player }
        val players = auction.players.map { p ->
            val t = tenders[p.id.v]
            if (t == null || p.teamId != null) p
            else p.copy(teamId = TeamId(t.team), status = PlayerStatus.ACTIVE,
                contract = FranchiseTag.tender(t.price, ctx.newYear))
        }
        val byId = players.associateBy { it.id.v }
        val kept = tenders.values.count { t -> byId[t.player]?.teamId?.v == t.team }
        return state.copy(players = players, deadMoney = auction.deadMoney, auction = auction, transitionKept = kept)
    }

    /** Not a SPEC 7 phase - setup the phases after it depend on. */
    private fun stepBuildPricer(
        ctx: OffseasonContext,
        state: OffseasonState,
    ): OffseasonState {
        val rostered = state.players.filter { it.teamId != null }
        val capRosters = rostered.groupBy { it.teamId!! }
        val leagueSpace = ctx.league.teams.sumOf { t ->
            CapManagement.spaceFor(
                capRosters[t.id] ?: emptyList(), ctx.newYear,
                state.deadMoney[t.id.v] ?: 0, carryover = t.finances.carryover).toLong()
        }.coerceAtLeast(1L)
        val openSpots = (League.TEAM_COUNT * League.ROSTER_SIZE -
            rostered.size - DraftRunner.ROUNDS * League.TEAM_COUNT).coerceAtLeast(1)
        val marketPool = state.players
            .filter { it.teamId == null }
            .sortedByDescending {
                MarketValue.score(it, ctx.scheme(null, it.position), ctx.newYear) *
                    (ctx.production[it.id.v] ?: 1f)
            }
            .take(openSpots)
        val pricer = MarketValue.pricer(
            rostered = marketPool,
            scheme = { p -> ctx.scheme(p.teamId, p.position) },
            year = ctx.newYear,
            payroll = (leagueSpace * ctx.league.tuning.ai.leagueSpendShare).toLong(),
            cap = CapManagement.capFor(ctx.newYear),
            production = ctx.production,
        )
        return state.copy(pricer = pricer, underContract = rostered.size)
    }

    /** Not a SPEC 7 phase in itself - what players want feeds several. */
    private fun stepPlayerIntent(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {
        val intentCtx = PlayerIntent.Context(
            winPct = ctx.winPct,
            scheme = ctx.scheme,
            pricer = state.requirePricer(),
            depthRank = state.depthRank,
            year = ctx.newYear,
        )
        val wishes = PlayerIntent.assess(
            ctx.league, state.players, intentCtx, rng.split("wishes|${ctx.newYear}"))
        val order = Picks.draftOrder(ctx.league.teams.map { it.id }, { id -> ctx.standings.record(id).winPct }, ctx.dynasty.results, ctx.dynasty.playoffs)
        val result = PlayerIntent.resolveTrades(
            ctx.league, state.players, wishes, state.deadMoney, intentCtx,
            rng.split("trades|${ctx.newYear}"), state.picks, order)
        return state.copy(
            players = result.players,
            deadMoney = result.deadMoney,
            wishes = state.wishes + wishes,
            trades = state.trades + result.moves,
            picks = result.picks,
            pickTrades = state.pickTrades + result.pickTrades,
        )
    }

    /**
     * Contenders a player or two from a title trading young players for a
     * star, before anyone re-signs - so they trade from the rosters under
     * contract (SPEC 8.4, without picks).
     */
    private fun stepContenderTrades(
        ctx: OffseasonContext,
        state: OffseasonState,
    ): OffseasonState {
        // This year's picks are valued by where they fall in the coming draft.
        val order = Picks.draftOrder(
            ctx.league.teams.map { it.id },
            { id -> ctx.standings.record(id).winPct },
            ctx.dynasty.results,
            ctx.dynasty.playoffs,
        )
        val result = ContenderTrades.run(
            ctx.league, state.players, state.deadMoney, ctx.scheme, ctx.winPct, ctx.newYear,
            state.picks, order)
        return state.copy(
            players = result.players,
            deadMoney = result.deadMoney,
            trades = state.trades + result.moves,
            picks = result.picks,
            pickTrades = state.pickTrades + result.pickTrades,
        )
    }

    /**
     * CBA Article 7: after a first-rounder's third season his club decides on
     * the fifth-year option. Decided before re-signing, so a club knows what
     * it has committed before it budgets for keeping its own.
     */
    private fun stepFifthYearOptions(
        ctx: OffseasonContext,
        state: OffseasonState,
    ): OffseasonState {
        val result = FifthYearOptions.decide(
            state.players, ctx.newYear, ctx.scheme, state.requirePricer(), state.depthRank, ctx.league.tuning.ai)
        return state.copy(
            players = result.players,
            optionsExercised = result.exercised,
            optionsDeclined = result.declined,
        )
    }

    /**
     * Part of SPEC 7 phase 4. Judgement, not compliance: every club reviews
     * everyone under contract - need, want, and whether it can afford to
     * move on (RosterReview). AI clubs act on it; the user's club keeps every
     * review as advice for the contracts screen and loses nobody to it.
     */
    private fun stepSeasonReview(
        ctx: OffseasonContext,
        state: OffseasonState,
    ): OffseasonState {
        val pricer = state.requirePricer()
        val user = ctx.dynasty.userTeamId
        val rosters = state.players.filter { it.teamId != null }.groupBy { it.teamId!! }
        val reviews = ctx.league.teams.associate { club ->
            club.id.v to RosterReview.review(
                club = club,
                roster = rosters[club.id] ?: emptyList(),
                year = ctx.newYear,
                scheme = { pos -> ctx.scheme(club.id, pos) },
                worth = { p -> pricer.annual(p, ctx.scheme(club.id, p.position), ctx.newYear) },
                ai = ctx.league.tuning.ai,
                t = ctx.league.tuning.review,
                rng = SplitMixRng(ctx.league.seed).split("review-read"),
            )
        }
        // The block first: a man the club can do without but is worth more than
        // he costs goes for a pick if another club wants him. One nobody takes
        // is kept - shopping and releasing for cost can't both apply to a man
        // (RosterReview), so he never falls to the release test.
        val shopped = reviews.filterKeys { it != user.v }.flatMap { (team, mine) ->
            mine.filter { it.call == ReviewCall.SHOP }.map { TeamId(team) to it.player }
        }
        val block = TradeBlock.shop(
            com.nflsim.engine.season.TradeDesk.Book(
                league = ctx.league,
                players = state.players,
                picks = state.picks,
                deadMoney = state.deadMoney,
                year = ctx.newYear,
                draftYear = ctx.newYear,
                order = Picks.draftOrder(ctx.league.teams.map { it.id }, { id -> ctx.standings.record(id).winPct },
                    ctx.dynasty.results, ctx.dynasty.playoffs),
                rosterLimit = OFFSEASON_ROSTER_LIMIT,
                scheme = { team, pos -> ctx.scheme(team, pos) },
            ),
            shopped, user, ctx.league.tuning.review,
        )
        val shopState = state.copy(
            players = block.book.players,
            picks = block.book.picks,
            deadMoney = block.book.deadMoney,
            trades = state.trades + block.moves,
            pickTrades = state.pickTrades + block.pickTrades,
            reviews = reviews,
        )

        val released = reviews.filterKeys { it != user.v }.values.flatten()
            .filter { it.call == ReviewCall.RELEASE }.associateBy { it.player }
        if (released.isEmpty()) return shopState

        val dead = shopState.deadMoney.toMutableMap()
        val cuts = mutableListOf<Release>()
        val players = shopState.players.map { p ->
            val r = released[p.id.v] ?: return@map p
            val team = p.teamId!!
            val deadCap = p.contract?.deadCap(ctx.newYear)?.thisYear ?: 0
            dead[team.v] = (dead[team.v] ?: 0) + deadCap
            cuts += Release(
                p.id.v, p.name, p.position.label, team.v,
                overall(p, ctx.scheme(team, p.position)),
                p.capHit(ctx.newYear) - deadCap, deadCap,
                // Where he stood, why he went and what it saved, as the advice card reads it.
                reason = r.reasons.joinToString("; "),
            )
            p.copy(teamId = null, contract = null, status = PlayerStatus.FREE_AGENT)
        }
        return shopState.copy(
            players = players,
            deadMoney = dead,
            valueCuts = shopState.valueCuts + cuts,
        )
    }

    /**
     * Part of SPEC 7 phase 4. Deals that ran out do exactly that.
     *
     * Who each expiring player was with is remembered: a team gets first
     * call on its own before the market opens, and that is where most of
     * the money in a real offseason goes.
     */
    private fun stepContractsExpire(
        ctx: OffseasonContext,
        state: OffseasonState,
    ): OffseasonState {
        val previousTeam = mutableMapOf<Int, TeamId>()
        val players = state.players.map { p ->
            val stillUnder = p.contract?.isActive(ctx.newYear) == true
            if (stillUnder) p else {
                p.teamId?.let { previousTeam[p.id.v] = it }
                p.copy(teamId = null, contract = null,
                    status = PlayerStatus.FREE_AGENT, yearsInSystem = 0, yearsWithClub = 0)
            }
        }
        return state.copy(
            players = players,
            previousTeam = state.previousTeam + previousTeam,
        )
    }

    /**
     * Part of SPEC 7 phase 4, the compliance deadline.
     *
     * Runs before the draft so team needs reflect the roster a team can
     * actually afford rather than the one it wishes it had.
     */
    private fun stepCapCompliance(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {
        val (players, deadMoney, releases) = CapManagement.enforce(
            ctx.league, state.players, ctx.newYear, ctx.scheme,
            rng.split("cap|${ctx.newYear}"))
        return state.copy(
            players = players,
            deadMoney = deadMoney,
            releases = state.releases + releases,
        )
    }

    /** SPEC 7 phase 3. Age, decline and contract decide who walks away. */
    private fun stepRetirements(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {
        val retired = mutableListOf<Retirement>()
        val careers = mutableListOf<RetiredCareer>()
        val survivors = state.players.filter { p ->
            val ovr = overall(p, ctx.scheme(p.teamId, p.position))
            val retiring = Progression.retires(p, ctx.oldYear, ovr, rng, tn = ctx.league.tuning.progression)
            if (retiring) {
                retired += Retirement(p.id.v, p.name, p.position.label, p.age(ctx.oldYear), ovr,
                    reason = "retired")
                careers += RetiredCareer(
                    player = p.id.v,
                    name = p.name,
                    position = p.position.label,
                    age = p.age(ctx.oldYear),
                    overall = ovr,
                    proBowls = p.proBowls,
                    lastTeam = p.teamId?.v,
                    career = p.careerStats,
                    year = ctx.oldYear,
                )
            }
            !retiring
        }
        return state.copy(
            players = survivors,
            retirements = state.retirements + retired,
            retiredCareers = state.retiredCareers + careers,
        )
    }

    /**
     * Part of SPEC 7 phase 11, though it runs first today.
     *
     * Depth rank, not statistics. Inferring playing time from a stat line
     * gives every offensive lineman zero snaps, so linemen never developed
     * and the whole league's average slid a third of a point a year.
     */
    private fun stepDevelopment(
        ctx: OffseasonContext,
        state: OffseasonState,
        rng: Rng,
    ): OffseasonState {

        val developments = mutableListOf<Development>()
        var deltaSum = 0
        var deltaCount = 0
        val ageSum = mutableMapOf<String, Int>()
        val ageCount = mutableMapOf<String, Int>()
        val teamSum = mutableMapOf<Int, Int>()
        val teamCount = mutableMapOf<Int, Int>()
        val youngSum = mutableMapOf<Int, Int>()
        val youngCount = mutableMapOf<Int, Int>()
        val developed = state.players.map { p ->
            val progCtx = Progression.Context(
                year = ctx.oldYear,
                coaching = coachDevRating(ctx.league, p),
                snaps = snapsFromDepth(p, state.depthRank[p.id.v]), tuning = ctx.league.tuning.progression
            )
            val change = Progression.progress(p, progCtx, rng)
            deltaSum += change.delta
            deltaCount++
            val bracket = ageBracket(p.age(ctx.oldYear))
            ageSum[bracket] = (ageSum[bracket] ?: 0) + change.delta
            ageCount[bracket] = (ageCount[bracket] ?: 0) + 1
            p.teamId?.let {
                teamSum[it.v] = (teamSum[it.v] ?: 0) + change.delta
                teamCount[it.v] = (teamCount[it.v] ?: 0) + 1
                // Coaching only touches players who are still growing - SPEC
                // 7.1 leaves it out of the decline branch entirely. Mixing the
                // two hides the coaching signal under roster age.
                if (p.age(ctx.oldYear) <= 24) {
                    youngSum[it.v] = (youngSum[it.v] ?: 0) + change.delta
                    youngCount[it.v] = (youngCount[it.v] ?: 0) + 1
                }
            }
            if (kotlin.math.abs(change.delta) >= 4 || change.note != null) {
                developments += Development(
                    p.id.v, p.name, p.position.label, change.delta, change.note)
            }
            change.player
        }

        return state.copy(
            players = developed,
            developments = state.developments + developments,
            deltaSum = state.deltaSum + deltaSum,
            deltaCount = state.deltaCount + deltaCount,
            ageSum = ageSum,
            ageCount = ageCount,
            teamDeltaSum = teamSum,
            teamDeltaCount = teamCount,
            teamYoungSum = youngSum,
            teamYoungCount = youngCount,
        )
    }

    /**
     * Cuts every roster to 53, releasing the worst players in scheme terms.
     *
     * Filling rosters without cutting them let teams carry sixty players -
     * everyone under contract, plus seven draft picks, plus whatever free
     * agency added. A roster limit is what makes the draft a decision.
     *
     * Ability alone released guaranteed rookies to keep slightly better
     * minimum veterans. A player the club pays either way costs nothing
     * extra to keep, so his dead money counts in his favour.
     */
    internal fun enforceRosterLimit(
        league: League,
        players: List<Player>,
        year: Int,
        scheme: (TeamId?, Position) -> Scheme,
        /** Games camp's injuries will cost: a hurt man's settlement counts in his favour, as dead money does. */
        hurt: Map<Int, Int> = emptyMap(),
        /**
         * Men traded to their club at camp (CampDecisions): kept ahead of
         * everyone else, so each takes a place at his position before the
         * club's own men do. Only more of them at one position than its
         * template, on a roster full everywhere else, could still lose one.
         */
        arrived: Set<Int> = emptySet(),
    ): List<Player> {
        val byTeam = players.filter { it.teamId != null }.groupBy { it.teamId!! }
        val released = mutableListOf<Player>()
        val kept = mutableListOf<Player>()

        league.teams.forEach { team ->
            // The reserve lists are not the 53: they stay, and the cut is made among the rest.
            val (reserve, roster) = (byTeam[team.id] ?: emptyList()).partition(com.nflsim.engine.season.InjuredReserve::onReserve)
            kept += reserve
            if (roster.size <= ROSTER_LIMIT) { kept += roster; return@forEach }

            fun keepValue(p: Player) =
                rosterValue(p, scheme(team.id, p.position), year, team.gm.winNowVsFuture, league.tuning.ai) +
                ((p.contract?.deadCap(year)?.thisYear ?: 0) +
                    com.nflsim.engine.season.InjuredReserve.settlement(p, year, gamesOut = hurt[p.id.v] ?: 0)) /
                1_000f * league.tuning.ai.cutDeadMoneyWeight

            // A man the club traded for at camp first; then of two worth the same, the lower id is
            // kept: the cut must not turn on the order the list is in.
            val byKeep = compareByDescending<Player> { it.id.v in arrived }.thenByDescending { keepValue(it) }.thenBy { it.id.v }

            // Protect the positional minimums first, then keep the best of the
            // rest - otherwise a team cuts its only long snapper to keep a
            // seventh receiver.
            val protectedIds = mutableSetOf<Int>()
            TeamNeeds.ROSTER_TEMPLATE.forEach { (position, required) ->
                roster.filter { it.position == position }
                    .sortedWith(byKeep)
                    .take(required)
                    .forEach { protectedIds += it.id.v }
            }

            val core = roster.filter { it.id.v in protectedIds }
            val fringe = roster.filter { it.id.v !in protectedIds }
                .sortedWith(byKeep)

            val room = (ROSTER_LIMIT - core.size).coerceAtLeast(0)
            kept += core + fringe.take(room)
            released += fringe.drop(room).map {
                it.copy(teamId = null, contract = null, status = PlayerStatus.FREE_AGENT)
            }
        }

        return kept + released + players.filter { it.teamId == null }
    }

    /**
     * Works out what happens to everyone nobody signed.
     *
     * A veteran who clears waivers and gets no calls retires - that is how the
     * majority of careers end, and it should read as a retirement in the news
     * rather than a player quietly vanishing from the league. A young player
     * in the same position waits, because somebody always needs a body in camp.
     *
     * Whatever is left after that is capped, so the wire stays a wire.
     */
    private fun resolveUnsigned(
        players: List<Player>,
        year: Int,
        scheme: (TeamId?, Position) -> Scheme,
        rng: Rng,
        ai: com.nflsim.engine.tuning.TuningTable.Ai,
    ): Pair<List<Player>, List<Retirement>> {
        // A practice squad player has a club, if not a contract: he is not waiting by the phone.
        val onSquad = { p: Player -> p.status == PlayerStatus.PRACTICE_SQUAD }
        val rostered = players.filter { it.teamId != null || onSquad(it) }
        val unsigned = players.filter { it.teamId == null && !onSquad(it) }
        val retirements = mutableListOf<Retirement>()

        val remaining = unsigned.filter { p ->
            val ovr = overall(p, scheme(null, p.position))
            val age = p.age(year)

            val byAge = when {
                age >= 33 -> 0.88f
                age >= 31 -> 0.70f
                age >= 29 -> 0.46f
                age >= 27 -> 0.26f
                age >= 25 -> 0.13f
                else -> 0.05f
            }
            // A player who can still play waits for the phone. A replacement
            // level thirty year old already knows.
            val quality = ((70 - ovr) / 70f).coerceIn(-0.30f, 0.30f)
            val stubbornness = (p.traits.workEthic - 50) / 400f

            val chance = (byAge * (1f + quality) - stubbornness).coerceIn(0.01f, 0.97f)
            val walks = rng.nextFloat() < chance

            if (walks) {
                retirements += Retirement(
                    p.id.v, p.name, p.position.label, age, ovr,
                    reason = if (age >= 30) "released, did not sign" else "washed out",
                )
            }
            !walks
        }

        // Anyone still unsigned after that stays available, up to a limit.
        val pool = remaining
            .sortedByDescending {
                overall(it, scheme(null, it.position)) - (it.age(year) - 26).coerceAtLeast(0) * 2
            }
            .take(ai.freeAgentPool)

        return (rostered + pool) to retirements
    }

    private const val ROSTER_LIMIT = 53

    /** Brackets match the age histogram in the CLI health check. */
    fun ageBracket(age: Int): String = when {
        age <= 24 -> "21-24"
        age <= 27 -> "25-27"
        age <= 30 -> "28-30"
        else -> "31+"
    }

    private fun List<Int>.averageOrZero(): Float =
        if (isEmpty()) 0f else sum().toFloat() / size

    /**
     * Signs free agents until every roster is legal, best fit first.
     *
     * A full market with competing offers and reservation prices is SPEC 8.3
     * and comes next; this is the part that has to exist for a second season
     * to be playable at all.
     */
    private fun fillRosters(
        league: League,
        players: List<Player>,
        year: Int,
        deadMoney: Map<Int, Int>,
        scheme: (TeamId?, Position) -> Scheme,
        pricer: MarketValue.Pricer,
        rng: Rng,
        /** A club that signed its own camp bodies - the user's - left out of the fill. */
        skip: TeamId? = null,
        /** Men the user's club let walk: it signs one back only if he is willing. */
        letGo: Map<Int, TeamId> = emptyMap(),
    ): Pair<List<Player>, List<Signing>> {
        val roster = players.filter { it.teamId != null }
            .groupBy { it.teamId!! }
            .mapValues { it.value.toMutableList() }
            .toMutableMap()
        val freeAgents = players.filter { it.teamId == null }.toMutableList()
        val signings = mutableListOf<Signing>()
        var nextId = (players.maxOfOrNull { it.id.v } ?: 0) + 1

        // Worst teams pick first, same as the draft - it keeps the league from
        // pooling every spare player on the same three rosters.
        val order = league.teams.map { it.id }.shuffled(rng)

        TeamNeeds.ROSTER_TEMPLATE.forEach { (position, required) ->
            order.forEach { teamId ->
                if (teamId == skip) return@forEach
                val current = roster.getOrPut(teamId) { mutableListOf() }
                // A man on a reserve list does not fill his position: he is not one of the 53.
                var have = current.count { it.position == position && !com.nflsim.engine.season.InjuredReserve.onReserve(it) }
                while (have < required) {
                    // A man this club let walk comes back only if he wants to.
                    val candidates = freeAgents.filter { p ->
                        p.position == position &&
                            (letGo[p.id.v] != teamId || Extensions.willingToReturn(p, league.tuning))
                    }
                    val best = candidates.maxByOrNull { p ->
                        rosterValue(p, scheme(teamId, position), year,
                            league.team(teamId).gm.winNowVsFuture, league.tuning.ai) + rng.gaussian(0f, league.tuning.ai.fillSpread)
                    }

                    // A league genuinely runs out of long snappers - only 32
                    // exist and a draft class rarely has one. Rather than
                    // leave a team without a position it has to field, sign a
                    // camp body: replacement level, minimum money, exactly the
                    // player a real team signs off the street in August.
                    val pick = best ?: PlayerGenerator.generate(
                        id = PlayerId(nextId++),
                        position = position,
                        targetOverall = league.tuning.ai.campBody + rng.nextInt(league.tuning.ai.campBodySpread),
                        year = year,
                        rng = rng,
                        teamId = null,
                        ageBias = -1,
                    )

                    freeAgents.remove(pick)

                    // What he is worth, or what the team can afford, whichever
                    // is less. A capped-out team fills its roster with minimum
                    // deals, which is exactly how a good roster gets thin.
                    val worth = pricer.annual(pick, scheme(teamId, position), year)
                    val space = CapManagement.spaceFor(current, year, deadMoney[teamId.v] ?: 0,
                        carryover = league.team(teamId).finances.carryover)
                    val value = when {
                        space <= Contract.MIN_BASE_SALARY * 2 -> Contract.MIN_BASE_SALARY
                        else -> worth.coerceAtMost((space / 3).coerceAtLeast(Contract.MIN_BASE_SALARY))
                    }

                    val signed = pick.copy(
                        teamId = teamId,
                        status = PlayerStatus.ACTIVE,
                        yearsInSystem = 0, yearsWithClub = 0,
                        contract = Contract.of(
                            // An undrafted rookie signs for three years (CBA Article 7).
                            years = when {
                                pick.accruedSeasons == 0 -> 3
                                value > 12_000 -> 4
                                value > 5_000 -> 3
                                else -> 2
                            },
                            totalValue = value * 3,
                            signedYear = year,
                        ),
                    )
                    current += signed
                    signings += Signing(signed.id.v, signed.name, position.label, teamId.v, value)
                    have++
                }
            }
        }

        // Anyone still on the street stays a free agent, available in season.
        val assigned = roster.values.flatten()
        val stillFree = freeAgents.map { it.copy(teamId = null, status = PlayerStatus.FREE_AGENT) }
        return (assigned + stillFree) to signings
    }

    /**
     * How well a player's coaches develop him: his position coach mostly,
     * his head coach some - the head coach sets the culture, but it is the
     * position coach who runs his individual drills every day.
     *
     * A free agent between teams and a camp body with no staff assigned yet
     * get a league-average guess rather than a hole in the calculation.
     */
    private fun coachDevRating(league: League, player: Player): Int {
        val staff = player.teamId?.let { league.team(it).staff } ?: return league.tuning.progression.defaultCoaching
        val positionDev = staff.positionCoaches[player.position.group]
            ?.let { league.coaches[it] }?.ratings?.development
        val headDev = league.coaches[staff.headCoach]?.ratings?.development
        return when {
            positionDev != null && headDev != null -> (positionDev * 0.65f + headDev * 0.35f).toInt()
            positionDev != null -> positionDev
            headDev != null -> headDev
            else -> league.tuning.progression.defaultCoaching
        }
    }

    /**
     * Playing time from where a player sits on the depth chart.
     *
     * A starting guard takes a thousand snaps and records no statistics at
     * all, so a stat line is the wrong place to look. Rank is.
     */
    private fun snapsFromDepth(player: Player, rank: Int?): Int {
        if (player.teamId == null) return 0
        val starters = TeamNeeds.requiredStarters(player.position)
        return when {
            rank == null -> 120
            rank < starters -> 950
            rank < starters + 1 -> 420
            rank < starters + 2 -> 190
            else -> 70
        }
    }
}
