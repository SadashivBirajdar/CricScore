package com.sadashiv.cricscore.domain

import java.util.Locale

private fun identity(value: String) = value.trim().lowercase(Locale.ROOT)

data class PlayerStats(
    val name: String,
    val team: String,
    val battingInnings: Int = 0,
    val runs: Int = 0,
    val ballsFaced: Int = 0,
    val dismissals: Int = 0,
    val highestScore: Int = 0,
    val fours: Int = 0,
    val sixes: Int = 0,
    val fifties: Int = 0,
    val hundreds: Int = 0,
    val bowlingInnings: Int = 0,
    val ballsBowled: Int = 0,
    val runsConceded: Int = 0,
    val wickets: Int = 0,
    val bestWickets: Int = 0,
    val bestRuns: Int = 0,
    val matchesPlayed: Int = 0
) {
    val battingAverage: Double? get() = if (dismissals > 0) runs.toDouble() / dismissals else null
    val strikeRate: Double? get() = if (ballsFaced > 0) runs * 100.0 / ballsFaced else null
    val economy: Double? get() = if (ballsBowled > 0) runsConceded * 6.0 / ballsBowled else null
    val bowlingAverage: Double? get() = if (wickets > 0) runsConceded.toDouble() / wickets else null
    val bowlingStrikeRate: Double? get() = if (wickets > 0) ballsBowled.toDouble() / wickets else null
    val battingPoints: Double? get() = if (ballsFaced >= 12) runs + requireNotNull(strikeRate) / 10.0 else null
    val bowlingPoints: Double? get() = if (ballsBowled >= 6) wickets * 25.0 + maxOf(0.0, 12.0 - requireNotNull(economy)) * 2.0 else null
}

data class TournamentStats(val tournament: String, val completedMatches: Int, val players: List<PlayerStats>)

object TournamentStatistics {
    fun calculatePlayer(name: String, team: String?, matches: List<SavedMatch>): PlayerStats {
        val career = calculate(matches.map { it.copy(config = it.config.copy(tournament = "Career")) },
            combineTeams = team == null).singleOrNull()
        return career?.players?.firstOrNull {
            identity(it.name) == identity(name) && (team == null || identity(it.team) == identity(team))
        } ?: PlayerStats(name, team.orEmpty())
    }

    fun calculate(matches: List<SavedMatch>): List<TournamentStats> = calculate(matches, false)

    private fun calculate(matches: List<SavedMatch>, combineTeams: Boolean): List<TournamentStats> {
        return matches.groupBy { identity(it.config.tournament) }.values.map { group ->
            val players = linkedMapOf<Pair<String, String>, PlayerStats>()
            var completed = 0
            group.forEach { match ->
                val state = Cricket.calculate(match.config, match.deliveries)
                if (state.result == null) return@forEach
                completed++
                val participants = listOf(match.config.team1 to match.config.players1, match.config.team2 to match.config.players2)
                    .flatMap { (team, names) -> names.map { name -> team to name } }
                    .distinctBy { (team, name) -> (if (combineTeams) "" else identity(team)) to identity(name) }
                participants.forEach { (team, name) ->
                    val key = (if (combineTeams) "" else identity(team)) to identity(name)
                    val current = players[key] ?: PlayerStats(name, team)
                    players[key] = current.copy(matchesPlayed = current.matchesPlayed + 1)
                }
                state.innings.forEachIndexed { index, innings ->
                    val bowlingTeam = if (index == 0) match.config.team2 else match.config.team1
                    innings.batting.filter { it.appeared }.forEach { batter ->
                        val key = (if (combineTeams) "" else identity(innings.team)) to identity(batter.name)
                        val current = players[key] ?: PlayerStats(batter.name, innings.team)
                        players[key] = current.copy(
                            battingInnings = current.battingInnings + 1,
                            runs = current.runs + batter.runs,
                            ballsFaced = current.ballsFaced + batter.balls,
                            dismissals = current.dismissals + if (batter.dismissal.isNotEmpty()) 1 else 0,
                            highestScore = maxOf(current.highestScore, batter.runs),
                            fours = current.fours + batter.fours,
                            sixes = current.sixes + batter.sixes,
                            fifties = current.fifties + if (batter.runs in 50..99) 1 else 0,
                            hundreds = current.hundreds + if (batter.runs >= 100) 1 else 0
                        )
                    }
                    val usedBowlers = match.deliveries.filter { it.innings == index }.map { identity(it.bowler) }.toSet()
                    innings.bowling.filter { identity(it.name) in usedBowlers }.forEach { bowler ->
                        val key = (if (combineTeams) "" else identity(bowlingTeam)) to identity(bowler.name)
                        val current = players[key] ?: PlayerStats(bowler.name, bowlingTeam)
                        val best = current.bowlingInnings == 0 || bowler.wickets > current.bestWickets ||
                            (bowler.wickets == current.bestWickets && bowler.runs < current.bestRuns)
                        players[key] = current.copy(
                            bowlingInnings = current.bowlingInnings + 1,
                            ballsBowled = current.ballsBowled + bowler.balls,
                            runsConceded = current.runsConceded + bowler.runs,
                            wickets = current.wickets + bowler.wickets,
                            bestWickets = if (best) bowler.wickets else current.bestWickets,
                            bestRuns = if (best) bowler.runs else current.bestRuns
                        )
                    }
                }
            }
            TournamentStats(group.first().config.tournament, completed, players.values.toList())
        }.sortedBy { identity(it.tournament) }
    }
}
