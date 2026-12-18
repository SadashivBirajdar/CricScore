package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.*
import org.junit.Assert.*
import org.junit.Test

class TournamentTableTest {
    private val config = MatchConfig("A", "B", listOf("A1", "A2", "A3"),
        listOf("B1", "B2", "B3"), 1, emptySet(), "Cup")
    private fun ball(innings: Int, runs: Int = 0, extra: Extra = Extra.NONE,
                     dismissal: Dismissal = Dismissal.NONE, dismissed: String = "") =
        Delivery(innings, runs, extra, dismissal, dismissed, if (innings == 0) "B1" else "A1")

    @Test fun chaseUsesActualBallsAndOnlyCompletedMatchesCount() {
        val first = listOf(ball(0, 4), ball(0, 2)) + List(4) { ball(0) }
        val chase = listOf(ball(1, 4), ball(1, 4))
        val complete = SavedMatch(config = config, title = "A vs B", deliveries = first + chase)
        val pending = SavedMatch(config = config.copy(team1 = "C", team2 = "D"), title = "C vs D")
        val teams = TournamentTable.calculate(listOf(complete, pending)).single().teams
        val winner = teams.first()
        assertEquals("B", winner.team)
        assertEquals(2, winner.points)
        assertEquals(2, winner.ballsFaced)
        assertEquals(18.0, winner.netRunRate!!, 0.00001)
        assertEquals(-18.0, teams.first { it.team == "A" }.netRunRate!!, 0.00001)
        assertEquals(0, teams.first { it.team == "C" }.played)
    }

    @Test fun allOutUsesScheduledOversAndTieAwardsOnePoint() {
        val first = listOf(ball(0, dismissal = Dismissal.BOWLED, dismissed = "A1"),
            ball(0, dismissal = Dismissal.BOWLED, dismissed = "A3"))
        val second = List(6) { ball(1) }
        val match = SavedMatch(config = config, title = "A vs B", deliveries = first + second)
        val teams = TournamentTable.calculate(listOf(match)).single().teams
        assertTrue(teams.all { it.points == 1 && it.tied == 1 })
        assertEquals(6, teams.first { it.team == "A" }.ballsFaced)
        assertEquals(0.0, teams.first().netRunRate!!, 0.00001)
    }

    @Test fun wideOnlyWinningChaseDoesNotDivideByZero() {
        val first = List(6) { ball(0) }
        val match = SavedMatch(config = config, title = "A vs B",
            deliveries = first + ball(1, extra = Extra.WIDE))
        val teams = TournamentTable.calculate(listOf(match)).single().teams
        assertEquals("B", teams.first().team)
        assertNull(teams.first().netRunRate)
        assertNull(teams.last().netRunRate)
    }

    @Test fun tournamentNamesAreCaseInsensitiveAndTablesRemainSeparate() {
        val matches = listOf(SavedMatch(config = config, title = "one"),
            SavedMatch(config = config.copy(tournament = " CUP ", team1 = " C ", team2 = "D"), title = "two"),
            SavedMatch(config = config.copy(tournament = "Other"), title = "three"))
        val tables = TournamentTable.calculate(matches)
        assertEquals(2, tables.size)
        assertEquals(setOf("A", "B", "C", "D"), tables.first().teams.map { it.team }.toSet())
    }
}
