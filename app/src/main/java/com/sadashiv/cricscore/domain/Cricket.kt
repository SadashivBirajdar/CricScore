package com.sadashiv.cricscore.domain

enum class Extra { NONE, WIDE, NO_BALL, BYE, LEG_BYE }
enum class Dismissal {
    NONE, BOWLED, CAUGHT, LBW, STUMPED, HIT_WICKET, RUN_OUT;

    val allowsNonStrikerSelection: Boolean
        get() = this in setOf(BOWLED, CAUGHT, STUMPED, HIT_WICKET, RUN_OUT)
}

data class MatchConfig(
    val team1: String,
    val team2: String,
    val players1: List<String>,
    val players2: List<String>,
    val overs: Int,
    val powerOvers: Set<Int>,
    val tournament: String = "Unassigned",
    val manualSelection: Boolean = false,
    val tournamentId: String = "",
    val stage: MatchStage = MatchStage.LEAGUE,
    val tieWinner: String = ""
)

data class Delivery(
    val innings: Int,
    val runs: Int,
    val extra: Extra,
    val dismissal: Dismissal,
    val dismissed: String,
    val bowler: String,
    val striker: String = "",
    val nonStriker: String = "",
    val powerOver: Boolean? = null
)

data class Batting(val name: String, var runs: Int = 0, var balls: Int = 0,
                   var fours: Int = 0, var sixes: Int = 0, var dismissal: String = "",
                   var appeared: Boolean = false)
data class Bowling(val name: String, var balls: Int = 0, var runs: Int = 0, var wickets: Int = 0)
data class FallOfWicket(val wicket: Int, val runs: Int, val batter: String, val legalBalls: Int)
data class PowerOverDetails(
    val over: Int,
    val runs: Int = 0,
    val extras: Int = 0,
    val wickets: Int = 0,
    val deductions: Int = 0,
    val legalBalls: Int = 0,
    val bowler: String = ""
) {
    val netRuns: Int get() = runs - deductions
}

data class InningsState(
    val team: String,
    val batting: List<Batting>,
    val bowling: List<Bowling>,
    val striker: String,
    val nonStriker: String,
    val runs: Int,
    val wickets: Int,
    val legalBalls: Int,
    val extras: Int,
    val penalties: Int,
    val currentBowler: String,
    val previousBowler: String,
    val complete: Boolean,
    val powerOver: Boolean? = null,
    val powerOverUsed: Boolean = false,
    val fallOfWickets: List<FallOfWicket> = emptyList(),
    val powerOvers: List<PowerOverDetails> = emptyList()
) {
    val runRate: Double? get() = if (legalBalls == 0) null else runs * 6.0 / legalBalls
}

data class MatchState(val innings: List<InningsState>, val result: String?) {
    val current: InningsState get() = innings.last()
}

object Cricket {
    fun calculate(config: MatchConfig, deliveries: List<Delivery>): MatchState {
        val first = innings(config, 0, deliveries.filter { it.innings == 0 }, null)
        if (!first.complete) return MatchState(listOf(first), null)
        val second = innings(config, 1, deliveries.filter { it.innings == 1 }, first.runs)
        val result = if (!second.complete) null else when {
            second.runs > first.runs -> "${config.team2} won by ${config.players2.size - 1 - second.wickets} wickets"
            second.runs < first.runs -> "${config.team1} won by ${first.runs - second.runs} runs"
            else -> "Match tied"
        }
        return MatchState(listOf(first, second), result)
    }

    private fun innings(config: MatchConfig, index: Int, balls: List<Delivery>, target: Int?): InningsState {
        val players = if (index == 0) config.players1 else config.players2
        val fielders = if (index == 0) config.players2 else config.players1
        val batting = players.map { Batting(it) }
        val bowling = fielders.map { Bowling(it) }
        var striker = if (config.manualSelection) "" else players[0]
        var nonStriker = if (config.manualSelection) "" else players[1]
        var score = 0
        var wickets = 0
        var legal = 0
        var extras = 0
        var penalties = 0
        var currentBowler = ""
        var previousBowler = ""
        var powerOver: Boolean? = null
        var powerOverUsed = false
        val fallOfWickets = mutableListOf<FallOfWicket>()
        val powerOvers = linkedMapOf<Int, PowerOverDetails>()
        for (ball in balls) {
            if (config.manualSelection) {
                if (striker.isEmpty()) striker = ball.striker
                if (nonStriker.isEmpty()) nonStriker = ball.nonStriker
            }
            batting.first { it.name == striker }.appeared = true
            batting.first { it.name == nonStriker }.appeared = true
            if (currentBowler.isEmpty()) {
                powerOver = if (config.manualSelection) requireNotNull(ball.powerOver) else legal / 6 + 1 in config.powerOvers
                if (config.manualSelection && powerOver == true) powerOverUsed = true
            }
            val multiplier = if (powerOver == true) 2 else 1
            val extraBase = if (ball.extra == Extra.WIDE || ball.extra == Extra.NO_BALL) 1 else 0
            val batRuns = if (ball.extra == Extra.NONE || ball.extra == Extra.NO_BALL) ball.runs * multiplier else 0
            val extraRuns = (extraBase + if (ball.extra == Extra.WIDE || ball.extra == Extra.BYE || ball.extra == Extra.LEG_BYE) ball.runs else 0) * multiplier
            val penalty = if (multiplier == 2 && ball.dismissal != Dismissal.NONE) 5 else 0
            if (powerOver == true) {
                val over = legal / 6 + 1
                val details = powerOvers[over] ?: PowerOverDetails(over)
                powerOvers[over] = details.copy(
                    bowler = ball.bowler,
                    runs = details.runs + batRuns + extraRuns,
                    extras = details.extras + extraRuns,
                    wickets = details.wickets + if (ball.dismissal != Dismissal.NONE) 1 else 0,
                    deductions = details.deductions + penalty,
                    legalBalls = details.legalBalls + if (ball.extra != Extra.WIDE && ball.extra != Extra.NO_BALL) 1 else 0
                )
            }
            val batter = batting.first { it.name == striker }
            batter.runs += batRuns
            if (ball.extra != Extra.WIDE) batter.balls++
            if (batRuns > 0 && ball.runs == 4) batter.fours++
            if (batRuns > 0 && ball.runs == 6) batter.sixes++
            val bowler = bowling.first { it.name == ball.bowler }
            currentBowler = ball.bowler
            if (ball.extra != Extra.WIDE && ball.extra != Extra.NO_BALL) {
                legal++
                bowler.balls++
            }
            bowler.runs += batRuns + if (ball.extra == Extra.WIDE || ball.extra == Extra.NO_BALL) extraRuns else 0
            score += batRuns + extraRuns - penalty
            extras += extraRuns
            penalties += penalty
            if (ball.runs % 2 == 1) {
                val old = striker; striker = nonStriker; nonStriker = old
            }
            if (ball.dismissal != Dismissal.NONE) {
                wickets++
                fallOfWickets.add(FallOfWicket(wickets, score, ball.dismissed, legal))
                batting.first { it.name == ball.dismissed }.dismissal = ball.dismissal.name.replace('_', ' ').lowercase()
                if (ball.dismissal != Dismissal.RUN_OUT) bowler.wickets++
                val replacement = if (config.manualSelection) "" else
                    batting.firstOrNull { !it.appeared && it.name != striker && it.name != nonStriker }?.name.orEmpty()
                if (striker == ball.dismissed) striker = replacement else nonStriker = replacement
            }
            if (ball.extra != Extra.WIDE && ball.extra != Extra.NO_BALL && legal % 6 == 0) {
                val old = striker; striker = nonStriker; nonStriker = old
                previousBowler = currentBowler
                currentBowler = ""
                powerOver = null
            }
        }
        val complete = wickets >= players.size - 1 || legal >= config.overs * 6 ||
            (target != null && score > target)
        return InningsState(if (index == 0) config.team1 else config.team2, batting, bowling,
            striker, nonStriker, score, wickets, legal, extras, penalties,
            currentBowler, previousBowler, complete, powerOver, powerOverUsed, fallOfWickets, powerOvers.values.toList())
    }

    fun validate(config: MatchConfig, state: MatchState, ball: Delivery): String? {
        val current = state.current
        val index = state.innings.size - 1
        val fielders = if (index == 0) config.players2 else config.players1
        val batters = if (index == 0) config.players1 else config.players2
        val selectedStriker = if (config.manualSelection && current.striker.isEmpty()) ball.striker else current.striker
        val selectedNonStriker = if (config.manualSelection && current.nonStriker.isEmpty()) ball.nonStriker else current.nonStriker
        if (state.result != null || current.complete || ball.innings != index) return "This innings is complete."
        if (config.manualSelection) {
            if (selectedStriker !in batters || selectedNonStriker !in batters || selectedStriker == selectedNonStriker)
                return "Select two different batters."
            val used = current.batting.filter { it.appeared || it.dismissal.isNotEmpty() }.map { it.name }.toSet()
            if ((current.striker.isEmpty() && selectedStriker in used) || (current.nonStriker.isEmpty() && selectedNonStriker in used))
                return "Select a batter who has not yet batted."
            if (ball.powerOver == null) return "Choose whether this is a power over."
            if (current.currentBowler.isNotEmpty() && ball.powerOver != current.powerOver)
                return "The power-over choice cannot change during an over."
            if (current.currentBowler.isEmpty() && current.powerOverUsed && ball.powerOver)
                return "Only one power over is allowed per innings."
        }
        if (ball.bowler !in fielders) return "Select a bowler."
        if (current.currentBowler.isNotEmpty() && current.currentBowler != ball.bowler) return "The same bowler must finish the over."
        if (current.currentBowler.isEmpty() && current.previousBowler == ball.bowler) return "A bowler cannot bowl consecutive overs."
        if (ball.runs !in 0..6) return "Runs must be between 0 and 6."
        if ((ball.extra == Extra.BYE || ball.extra == Extra.LEG_BYE) && ball.runs == 0) return "Enter at least one bye or leg bye."
        if (ball.dismissal != Dismissal.NONE) {
            if (ball.dismissed != selectedStriker && ball.dismissed != selectedNonStriker) return "Select the dismissed batter."
            if (!ball.dismissal.allowsNonStrikerSelection && ball.dismissed != selectedStriker)
                return "Only the striker can be dismissed this way."
            if (ball.extra == Extra.NO_BALL && ball.dismissal != Dismissal.RUN_OUT)
                return "Only run out is supported on a no-ball."
            if (ball.extra == Extra.WIDE && ball.dismissal !in setOf(Dismissal.RUN_OUT, Dismissal.STUMPED, Dismissal.HIT_WICKET)) return "That dismissal is not valid on a wide."
            if (ball.extra != Extra.WIDE && ball.dismissal == Dismissal.STUMPED && ball.runs != 0) return "A stumping cannot include completed runs."
            if (ball.dismissal != Dismissal.RUN_OUT && ball.runs != 0) return "Only run outs can include completed runs in this scorer."
        }
        return null
    }

    fun overs(balls: Int) = "${balls / 6}.${balls % 6}"
}
