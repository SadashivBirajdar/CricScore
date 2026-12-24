package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.*
import org.junit.Assert.*
import org.junit.Test

class TournamentStatsTest {
    private fun completed(id: Long, tournament: String = "Cup", team: String = "A"): SavedMatch {
        val config = MatchConfig(team, "B", listOf("A1", "A2", "A3"), listOf("B1", "B2", "B3"),
            1, setOf(1), tournament)
        val first = listOf(
            Delivery(0, 4, Extra.NONE, Dismissal.NONE, "", "B1"),
            Delivery(0, 0, Extra.NONE, Dismissal.BOWLED, "A1", "B1")
        ) + List(4) { Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1") }
        val chase = Delivery(1, 4, Extra.NONE, Dismissal.NONE, "", "A1")
        return SavedMatch(id, "match", config, first + chase)
    }

    @Test fun careerStatsCombineTournamentsAndTransfersButCanScopeDuplicateNamesByTeam() {
        val first = completed(1)
        val transferred = completed(2, "Other", "New team").let {
            it.copy(config = it.config.copy(stage = MatchStage.SEMI_1))
        }
        val live = completed(3).copy(deliveries = emptyList())
        val career = TournamentStatistics.calculatePlayer(" a1 ", null, listOf(first, transferred, live))
        assertEquals(2, career.matchesPlayed)
        assertEquals(16, career.runs)
        assertEquals(2, career.battingInnings)
        assertEquals(2, career.bowlingInnings)
        assertEquals(1, TournamentStatistics.calculatePlayer("A1", "A", listOf(first, transferred)).matchesPlayed)
        assertEquals(0, TournamentStatistics.calculatePlayer("Unknown", null, listOf(first)).matchesPlayed)
    }

    @Test fun squadMembersCountAsPlayingWithoutHavingToBatOrBowl() {
        val stats = TournamentStatistics.calculatePlayer("B3", null, listOf(completed(1)))
        assertEquals(1, stats.matchesPlayed)
        assertEquals(0, stats.battingInnings)
        assertEquals(0, stats.bowlingInnings)
        assertEquals(0, stats.runs)
        assertNull(stats.strikeRate)
        assertNull(stats.economy)
    }

    @Test fun aggregatesCompletedMatchesByTournamentNamePlayerAndTeam() {
        val live = completed(3).let { it.copy(deliveries = it.deliveries.dropLast(1)) }
        val tournaments = TournamentStatistics.calculate(listOf(completed(1), completed(2, "cUp"), live,
            completed(4, "Other"), completed(5, "Cup", "Different team")))
        val cup = tournaments.first { it.tournament == "Cup" }
        assertEquals(3, cup.completedMatches)
        val a = cup.players.first { it.name == "A1" && it.team == "A" }
        assertEquals(16, a.runs)
        assertEquals(4, a.ballsFaced)
        assertEquals(2, a.dismissals)
        assertEquals(8.0, a.battingAverage!!, 0.001)
        assertEquals(8, a.highestScore)
        assertEquals(2, a.fours)
        assertNull(a.battingPoints)
        assertEquals(8, cup.players.first { it.name == "A1" && it.team == "Different team" }.runs)
        val b = cup.players.first { it.name == "B1" }
        assertEquals(3, b.wickets)
        assertEquals(18, b.ballsBowled)
        assertEquals(24, b.runsConceded)
        assertEquals(1, b.bestWickets)
        assertEquals(8, b.bestRuns)
        assertEquals(8.0, b.economy!!, 0.001)
        assertEquals(83.0, b.bowlingPoints!!, 0.001)
        assertEquals(1, tournaments.first { it.tournament == "Other" }.completedMatches)
    }

    @Test fun rankingThresholdAndUndoAreRecomputed() {
        val matches = (1L..6L).map { completed(it) }
        val stats = TournamentStatistics.calculate(matches).single()
        val a = stats.players.first { it.team == "A" && it.name == "A1" }
        assertEquals(12, a.ballsFaced)
        assertEquals(48, a.runs)
        assertEquals(400.0, a.strikeRate!!, 0.001)
        assertEquals(88.0, a.battingPoints!!, 0.001)
        val undone = matches.dropLast(1) + matches.last().let { it.copy(deliveries = it.deliveries.dropLast(1)) }
        val afterUndo = TournamentStatistics.calculate(undone).single()
        assertEquals(5, afterUndo.completedMatches)
        assertNull(afterUndo.players.first { it.team == "A" && it.name == "A1" }.battingPoints)
    }

    @Test fun notOutsAndBowlingQualificationUseScorecardRules() {
        val stats = TournamentStatistics.calculate(listOf(completed(1))).single()
        val b2 = stats.players.first { it.name == "B2" }
        assertEquals(1, b2.battingInnings)
        assertEquals(0, b2.ballsFaced)
        assertNull(b2.battingAverage)
        val a1 = stats.players.first { it.name == "A1" && it.team == "A" }
        assertEquals(1, a1.ballsBowled)
        assertNull(a1.bowlingPoints)
    }

    @Test fun widesAndNoBallsAffectEconomyWithoutAddingLegalBalls() {
        val match = completed(1)
        val wide = Delivery(0, 0, Extra.WIDE, Dismissal.NONE, "", "B1")
        val noBall = Delivery(0, 0, Extra.NO_BALL, Dismissal.NONE, "", "B1")
        val balls = match.deliveries.take(2) + listOf(wide, noBall) + match.deliveries.drop(2)
        val score = Cricket.calculate(match.config, balls)
        assertNotNull(score.result)
        val stats = TournamentStatistics.calculate(listOf(match.copy(deliveries = balls))).single()
        val bowler = stats.players.first { it.name == "B1" }
        assertEquals(6, bowler.ballsBowled)
        assertEquals(12, bowler.runsConceded)
        assertEquals(12.0, bowler.economy!!, 0.001)
        assertEquals(25.0, bowler.bowlingPoints!!, 0.001)
    }
}
