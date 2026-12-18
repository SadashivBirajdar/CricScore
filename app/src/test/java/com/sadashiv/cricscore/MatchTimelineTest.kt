package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.*
import org.junit.Assert.*
import org.junit.Test

class MatchTimelineTest {
    private val config = MatchConfig("A", "B", listOf("A1", "A2", "A3"),
        listOf("B1", "B2", "B3"), 2, emptySet(), manualSelection = true)

    @Test fun commentaryAndOverSummaryIncludeExtrasAndPowerDeductions() {
        val balls = listOf(
            Delivery(0, 0, Extra.WIDE, Dismissal.NONE, "", "B1", "A1", "A2", true),
            Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1", "A1", "A2", true),
            Delivery(0, 0, Extra.NONE, Dismissal.RUN_OUT, "A1", "B1", "A2", "A1", true),
            Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1", "A2", "A3", true),
            Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1", "A2", "A3", true),
            Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1", "A2", "A3", true),
            Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1", "A2", "A3", true)
        )
        val timeline = MatchTimeline.build(config, balls)
        val summary = (timeline.first() as TimelineItem.Over).summary
        assertEquals(-1, summary.runs)
        assertEquals(-1, summary.overRuns)
        assertEquals(1, summary.wickets)
        assertEquals(listOf("2wd", "2", "-5W", "0", "0", "0", "0"), summary.balls.map { it.symbol })
        assertEquals(4, summary.bowler.runs)
        assertEquals(0, summary.bowler.wickets)
        val comments = timeline.filterIsInstance<TimelineItem.Ball>().reversed()
        assertEquals(-1, comments.sumOf { it.change })
        assertEquals("-5W", comments[2].marker.symbol)
        assertEquals(BallHighlight.WICKET, comments[2].marker.highlight)
        assertEquals("B1", comments[2].bowler)
        assertEquals("A2", comments[2].batter)
        assertEquals(-1, comments.last().score)
        assertEquals(1, comments.last().wickets)
        assertEquals("0.1", comments[0].commentary.number)
        assertEquals("0.1", comments[1].commentary.number)
        assertEquals("B1 to A1, 1 run (power over: +2 team runs)", comments[1].commentary.description)
        assertTrue(comments[2].commentary.description.contains("A1 run out"))
        assertEquals("0.6", comments.last().commentary.number)
    }

    @Test fun legacyDeliveryCommentaryUsesReplayedStrikerAndUndoRecalculates() {
        val legacy = config.copy(manualSelection = false)
        val ball = Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1")
        val second = Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1")
        val items = MatchTimeline.build(legacy, listOf(ball, second)).filterIsInstance<TimelineItem.Ball>()
        assertEquals("B1 to A2, no run", items[0].commentary.description)
        assertEquals("B1 to A1, 1 run", items[1].commentary.description)
        assertEquals(1, MatchTimeline.build(legacy, listOf(ball)).size)
    }

    @Test fun summariesAreSeparateAcrossInningsAndOnlyForCompleteOvers() {
        val short = config.copy(overs = 1, manualSelection = false)
        val first = List(6) { Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1") }
        val second = listOf(Delivery(1, 0, Extra.NONE, Dismissal.NONE, "", "A1"))
        val timeline = MatchTimeline.build(short, first + second)
        assertEquals(1, timeline.filterIsInstance<TimelineItem.Over>().size)
        assertEquals(1, (timeline.first() as TimelineItem.Ball).innings)
        assertEquals("0.1", (timeline.first() as TimelineItem.Ball).commentary.number)
        assertEquals(0, timeline.filterIsInstance<TimelineItem.Over>().single().summary.innings)
    }

    @Test fun sixthBallWicketAndIllegalBallsAreIncludedOnlyWhenOverCompletes() {
        val automatic = config.copy(manualSelection = false)
        val firstFive = List(5) { Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1") }
        val wide = Delivery(0, 0, Extra.WIDE, Dismissal.NONE, "", "B1")
        val noBall = Delivery(0, 0, Extra.NO_BALL, Dismissal.NONE, "", "B1")
        val wicket = Delivery(0, 0, Extra.NONE, Dismissal.RUN_OUT, "A1", "B1")
        val incomplete = firstFive + wide + noBall
        assertTrue(MatchTimeline.build(automatic, incomplete).none { it is TimelineItem.Over })
        val summary = (MatchTimeline.build(automatic, incomplete + wicket).first() as TimelineItem.Over).summary
        assertEquals(listOf("0", "0", "0", "0", "0", "1wd", "1nb", "0W"), summary.balls.map { it.symbol })
        assertEquals(2, summary.overRuns)
        assertEquals(1, summary.wickets)
        assertEquals(0, summary.bowler.wickets)
        assertEquals(6, summary.bowler.balls)
        val edited = MatchTimeline.build(automatic, incomplete + wicket.copy(dismissal = Dismissal.NONE, dismissed = "", runs = 1))
        val corrected = (edited.first() as TimelineItem.Over).summary
        assertEquals(3, corrected.overRuns)
        assertEquals(0, corrected.wickets)
    }

    @Test fun highlightsUseDeliveryTypeRatherThanDoubledOrNetScore() {
        val automatic = config.copy(manualSelection = false, powerOvers = setOf(1))
        fun ball(runs: Int, extra: Extra = Extra.NONE) = Delivery(0, runs, extra, Dismissal.NONE, "", "B1")
        val deliveries = listOf(ball(0, Extra.WIDE), ball(4, Extra.NO_BALL), ball(4), ball(6),
            ball(2), ball(4, Extra.BYE), ball(0), ball(0))
        val timeline = MatchTimeline.build(automatic, deliveries)
        val balls = timeline.filterIsInstance<TimelineItem.Ball>().reversed()
        assertEquals(listOf(BallHighlight.WIDE, BallHighlight.NO_BALL, BallHighlight.FOUR, BallHighlight.SIX,
            BallHighlight.NORMAL, BallHighlight.NORMAL, BallHighlight.NORMAL, BallHighlight.NORMAL),
            balls.map { it.marker.highlight })
        assertEquals("8", balls[2].marker.symbol)
        assertEquals("4", balls[4].marker.symbol)
        val summary = timeline.filterIsInstance<TimelineItem.Over>().single().summary
        assertEquals(balls.map { it.marker }, summary.balls)
        val edited = MatchTimeline.build(automatic, deliveries.dropLast(1) + ball(6))
        assertEquals(BallHighlight.SIX, edited.filterIsInstance<TimelineItem.Ball>().first().marker.highlight)
    }

    @Test fun wicketsOverrideExtraHighlightsAndKeepTheirSymbols() {
        val automatic = config.copy(manualSelection = false, powerOvers = setOf(1))
        listOf(Extra.NONE to "-5W", Extra.WIDE to "-3wdW", Extra.NO_BALL to "-3nbW").forEach { (extra, symbol) ->
            val ball = Delivery(0, 0, extra, Dismissal.RUN_OUT, "A1", "B1")
            val marker = MatchTimeline.build(automatic, listOf(ball))
                .filterIsInstance<TimelineItem.Ball>().single().marker
            assertEquals(symbol, marker.symbol)
            assertEquals(BallHighlight.WICKET, marker.highlight)
            val corrected = MatchTimeline.build(automatic, listOf(ball.copy(dismissal = Dismissal.NONE, dismissed = "")))
                .filterIsInstance<TimelineItem.Ball>().single().marker
            assertNotEquals(BallHighlight.WICKET, corrected.highlight)
        }
    }
}
