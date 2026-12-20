package com.sadashiv.cricscore.domain

import java.util.Locale

data class TeamStanding(
    val team: String,
    val played: Int = 0,
    val won: Int = 0,
    val lost: Int = 0,
    val tied: Int = 0,
    val points: Int = 0,
    val runsFor: Int = 0,
    val ballsFaced: Int = 0,
    val runsAgainst: Int = 0,
    val ballsBowled: Int = 0
) {
    val netRunRate: Double? get() =
        if (ballsFaced == 0 || ballsBowled == 0) null
        else runsFor * 6.0 / ballsFaced - runsAgainst * 6.0 / ballsBowled
}

data class TournamentStandings(val tournament: String, val teams: List<TeamStanding>)

object TournamentTable {
    private fun key(value: String) = value.trim().lowercase(Locale.ROOT)

    fun calculate(matches: List<SavedMatch>): List<TournamentStandings> =
        matches.groupBy { key(it.config.tournament) }.values.map { group ->
            val teams = linkedMapOf<String, TeamStanding>()
            group.forEach { match ->
                val config = match.config
                if (config.stage != MatchStage.LEAGUE) return@forEach
                val firstKey = key(config.team1)
                val secondKey = key(config.team2)
                teams.putIfAbsent(firstKey, TeamStanding(config.team1.trim()))
                teams.putIfAbsent(secondKey, TeamStanding(config.team2.trim()))
                val state = Cricket.calculate(config, match.deliveries)
                if (state.result == null) return@forEach
                val first = state.innings[0]
                val second = state.innings[1]
                val firstBalls = if (first.wickets >= config.players1.size - 1) config.overs * 6 else first.legalBalls
                val secondBalls = if (second.wickets >= config.players2.size - 1) config.overs * 6 else second.legalBalls
                fun update(team: TeamStanding, scored: InningsState, faced: Int, conceded: InningsState, bowled: Int): TeamStanding {
                    val win = scored.runs > conceded.runs
                    val tie = scored.runs == conceded.runs
                    return team.copy(played = team.played + 1, won = team.won + if (win) 1 else 0,
                        lost = team.lost + if (!win && !tie) 1 else 0, tied = team.tied + if (tie) 1 else 0,
                        points = team.points + if (win) 2 else if (tie) 1 else 0,
                        runsFor = team.runsFor + scored.runs, ballsFaced = team.ballsFaced + faced,
                        runsAgainst = team.runsAgainst + conceded.runs, ballsBowled = team.ballsBowled + bowled)
                }
                teams[firstKey] = update(teams.getValue(firstKey), first, firstBalls, second, secondBalls)
                teams[secondKey] = update(teams.getValue(secondKey), second, secondBalls, first, firstBalls)
            }
            TournamentStandings(group.first().config.tournament,
                teams.values.sortedWith(compareByDescending<TeamStanding> { it.points }
                    .thenByDescending { it.netRunRate ?: Double.NEGATIVE_INFINITY }.thenBy { key(it.team) }))
        }.sortedBy { key(it.tournament) }
}
