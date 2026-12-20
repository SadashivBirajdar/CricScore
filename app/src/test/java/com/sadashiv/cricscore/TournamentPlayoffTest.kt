package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.*
import org.junit.Assert.*
import org.junit.Test

class TournamentPlayoffTest {
    private val tournament = Tournament("cup", "Cup", seeds = listOf("A", "B", "C", "D"),
        slots = mapOf(MatchStage.SEMI_1 to 1L, MatchStage.SEMI_2 to 2L, MatchStage.FINAL to 3L))

    private fun fixture(id: Long, stage: MatchStage, first: String, second: String, firstRuns: Int, secondRuns: Int): SavedMatch {
        val config = MatchConfig(first, second, listOf("${first}1", "${first}2"),
            listOf("${second}1", "${second}2"), 1, emptySet(), "Cup", tournamentId = tournament.id, stage = stage)
        val deliveries = List(6) { Delivery(0, if (it == 0) firstRuns else 0, Extra.NONE, Dismissal.NONE, "", "${second}1") } +
            List(if (secondRuns > firstRuns) 1 else 6) {
                Delivery(1, if (it == 0) secondRuns else 0, Extra.NONE, Dismissal.NONE, "", "${first}1")
            }
        return SavedMatch(id = id, title = "$first vs $second", config = config, deliveries = deliveries)
    }

    @Test fun semifinalWinnersFeedTheFinalAndProduceAChampion() {
        val one = fixture(1, MatchStage.SEMI_1, "A", "D", 4, 0)
        val two = fixture(2, MatchStage.SEMI_2, "C", "B", 0, 4)
        val final = fixture(3, MatchStage.FINAL, "A", "B", 0, 4)
        val bracket = tournament.bracket(listOf(one, two, final))
        assertEquals(listOf("A", "D", "B", "C", "A", "B"), bracket.flatMap { listOf(it.first, it.second) })
        assertEquals("B", bracket.last().winner)
    }

    @Test fun incompletePendingOrTiedSemifinalsDoNotAdvanceUntilResolved() {
        val tie = fixture(1, MatchStage.SEMI_1, "A", "D", 0, 0)
        val two = fixture(2, MatchStage.SEMI_2, "B", "C", 4, 0)
        assertNull(tournament.bracket(listOf(tie, two.copy(pendingSync = true))).last().second)
        assertNull(tournament.bracket(listOf(tie, two)).last().first)
        val decided = MatchChange.ResolvePlayoffTie(tie, "D").applyTo(tie)
        assertEquals("D", tournament.bracket(listOf(decided, two)).last().first)
        assertNull(MatchChange.Undo(decided).applyTo(decided).playoffWinner())
    }

    @Test fun completedPlayoffsCountForPlayerStatsButNotLeaguePointsOrNrr() {
        val league = fixture(10, MatchStage.LEAGUE, "A", "B", 0, 4)
        val semi = fixture(1, MatchStage.SEMI_1, "A", "D", 4, 0)
        assertEquals(TournamentTable.calculate(listOf(league)), TournamentTable.calculate(listOf(league, semi)))
        val stats = TournamentStatistics.calculate(listOf(league, semi)).single()
        assertEquals(2, stats.completedMatches)
        assertTrue(stats.players.any { it.team == "D" })
    }

    @Test fun acceptsYouTubeUrlsButNeverArbitraryHostsOrIds() {
        val id = "aBcdEFGh1_2"
        assertEquals(id, YouTubeVideo.parse(id))
        assertEquals(id, YouTubeVideo.parse("https://www.youtube.com/watch?v=$id&t=1"))
        assertEquals(id, YouTubeVideo.parse("https://youtu.be/$id?si=test"))
        assertEquals(id, YouTubeVideo.parse("https://www.youtube.com/live/$id"))
        assertNull(YouTubeVideo.parse("https://www.youtube.com.example.org/watch?v=$id"))
        assertNull(YouTubeVideo.parse("http://www.youtube.com/watch?v=$id"))
        assertNull(YouTubeVideo.parse("https://youtu.be/$id/extra"))
        assertNull(YouTubeVideo.parse("https://youtu.be/"))
    }
}
