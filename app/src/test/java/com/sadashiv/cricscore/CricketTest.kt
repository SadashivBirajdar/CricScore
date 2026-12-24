package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.*
import org.junit.Assert.*
import org.junit.Test

class CricketTest {
    private val config = MatchConfig("A", "B", listOf("A1", "A2", "A3"),
        listOf("B1", "B2", "B3"), 2, setOf(1))

    private fun ball(runs: Int = 0, extra: Extra = Extra.NONE, dismissal: Dismissal = Dismissal.NONE,
                     dismissed: String = "", bowler: String = "B1", innings: Int = 0) =
        Delivery(innings, runs, extra, dismissal, dismissed, bowler)

    @Test fun runRateUsesLegalBallsInsteadOfDecimalOversAndIncludesExtras() {
        val normal = config.copy(powerOvers = emptySet())
        val balls = listOf(ball(4), ball(2, Extra.WIDE), ball(1, Extra.NO_BALL)) + List(6) { ball() }
        val score = Cricket.calculate(normal, balls).current
        assertEquals(7, score.legalBalls)
        assertEquals(9, score.runs)
        assertEquals(54.0 / 7, score.runRate!!, 0.000001)
        assertNull(Cricket.calculate(normal, emptyList()).current.runRate)
        assertNull(Cricket.calculate(normal, listOf(ball(extra = Extra.WIDE))).current.runRate)
        assertEquals(0.0, Cricket.calculate(normal, listOf(ball())).current.runRate!!, 0.0)
    }

    @Test fun fallOfWicketsTracksNonStrikerExtrasAndPowerDeductions() {
        val deliveries = listOf(ball(4),
            ball(extra = Extra.WIDE, dismissal = Dismissal.RUN_OUT, dismissed = "A2"),
            ball(1, Extra.NO_BALL, Dismissal.RUN_OUT, "A1"))
        val wickets = Cricket.calculate(config, deliveries).innings.first().fallOfWickets
        assertEquals(listOf(FallOfWicket(1, 5, "A2", 1), FallOfWicket(2, 4, "A1", 1)), wickets)
        assertEquals(wickets.take(1), Cricket.calculate(config, deliveries.dropLast(1)).current.fallOfWickets)
        val edited = deliveries.dropLast(1) + ball(1, Extra.NO_BALL)
        assertEquals(wickets.take(1), Cricket.calculate(config, edited).current.fallOfWickets)
    }

    @Test fun fallOfWicketsIsSeparateForEachInningsAndUsesCompletedOvers() {
        val normal = config.copy(overs = 1, powerOvers = emptySet())
        val first = List(5) { ball() } + ball(dismissal = Dismissal.BOWLED, dismissed = "A1")
        val second = listOf(ball(dismissal = Dismissal.BOWLED, dismissed = "B1", bowler = "A1", innings = 1))
        val score = Cricket.calculate(normal, first + second)
        assertEquals(listOf(FallOfWicket(1, 0, "A1", 6)), score.innings[0].fallOfWickets)
        assertEquals(listOf(FallOfWicket(1, 0, "B1", 1)), score.innings[1].fallOfWickets)
        assertTrue(Cricket.calculate(normal, emptyList()).current.fallOfWickets.isEmpty())
    }

    @Test fun powerOverDoublesAllRunsAndDeductsFivePerWicket() {
        val balls = listOf(ball(4), ball(2, Extra.WIDE), ball(1, Extra.NO_BALL),
            ball(2, Extra.BYE), ball(dismissal = Dismissal.RUN_OUT, dismissed = "A2"))
        val state = Cricket.calculate(config, balls).current
        assertEquals(17, state.runs) // 8 + 6 + 4 + 4 - 5
        assertEquals(1, state.wickets)
        assertEquals(3, state.legalBalls)
        assertEquals(12, state.extras)
        assertEquals(5, state.penalties)
        assertEquals(10, state.batting.first { it.name == "A1" }.runs)
        assertEquals(18, state.bowling.first { it.name == "B1" }.runs)
        assertEquals(34.0, state.runRate!!, 0.0)
        assertEquals(listOf(PowerOverDetails(1, runs = 22, extras = 12, wickets = 1,
            deductions = 5, legalBalls = 3, bowler = "B1")), state.powerOvers)
        assertEquals(17, state.powerOvers.single().netRuns)
    }

    @Test fun powerOverDetailsAreSeparatePerInningsAndRecalculateAfterUndo() {
        val short = config.copy(overs = 1)
        val first = List(6) { ball() }
        val second = listOf(ball(1, innings = 1, bowler = "A1"))
        val state = Cricket.calculate(short, first + second)
        assertEquals(listOf(PowerOverDetails(1, legalBalls = 6, bowler = "B1")), state.innings[0].powerOvers)
        assertEquals(listOf(PowerOverDetails(1, runs = 2, legalBalls = 1, bowler = "A1")), state.innings[1].powerOvers)
        assertTrue(Cricket.calculate(short, first).innings[1].powerOvers.isEmpty())
        assertTrue(Cricket.calculate(config.copy(powerOvers = emptySet()), listOf(ball())).current.powerOvers.isEmpty())
    }

    @Test fun strikeChangesOnRunsAndAtOverEnd() {
        val state = Cricket.calculate(config, listOf(ball(1)) + List(5) { ball() }).current
        assertEquals("A1", state.striker)
        assertEquals("A2", state.nonStriker)
        assertEquals("B1", state.previousBowler)
        assertNull(Cricket.validate(config, MatchState(listOf(state), null), ball(bowler = "B2")))
        assertNotNull(Cricket.validate(config, MatchState(listOf(state), null), ball()))
    }

    @Test fun noBallDoesNotCreateFreeHitAndStillAllowsOnlyRunOutOnThatDelivery() {
        val state = Cricket.calculate(config, listOf(ball(extra = Extra.NO_BALL), ball(extra = Extra.WIDE)))
        assertNull(Cricket.validate(config, state, ball(dismissal = Dismissal.BOWLED, dismissed = "A1")))
        assertNull(Cricket.validate(config, state, ball(dismissal = Dismissal.RUN_OUT, dismissed = "A2")))
        assertEquals("Only run out is supported on a no-ball.",
            Cricket.validate(config, Cricket.calculate(config, emptyList()), ball(extra = Extra.NO_BALL,
                dismissal = Dismissal.BOWLED, dismissed = "A1")))
    }

    @Test fun selectedDismissalsAllowEitherBatterExceptForLbW() {
        val state = Cricket.calculate(config, emptyList())
        listOf(Dismissal.BOWLED, Dismissal.HIT_WICKET, Dismissal.CAUGHT, Dismissal.STUMPED)
            .forEach { dismissal ->
                assertNull(Cricket.validate(config, state, ball(dismissal = dismissal, dismissed = "A1")))
                assertNull(Cricket.validate(config, state, ball(dismissal = dismissal, dismissed = "A2")))
            }
        assertNull(Cricket.validate(config, state, ball(dismissal = Dismissal.LBW, dismissed = "A1")))
        assertEquals("Only the striker can be dismissed this way.",
            Cricket.validate(config, state, ball(dismissal = Dismissal.LBW, dismissed = "A2")))
    }

    @Test fun chaseAndUndoRecomputeResult() {
        val short = config.copy(overs = 1, powerOvers = emptySet())
        val first = listOf(ball(1)) + List(5) { ball() }
        val started = Cricket.calculate(short, first)
        assertEquals(2, started.innings.size)
        assertNull(started.result)
        val chase = ball(2, bowler = "A1", innings = 1)
        assertEquals("B won by 2 wickets", Cricket.calculate(short, first + chase).result)
        assertNull(Cricket.calculate(short, first).result)
    }

    @Test fun allOutStartsNextInningsAndAllowsNegativePowerScore() {
        val deliveries = listOf(ball(dismissal = Dismissal.BOWLED, dismissed = "A1"),
            ball(dismissal = Dismissal.RUN_OUT, dismissed = "A3"))
        val state = Cricket.calculate(config, deliveries)
        assertEquals(-10, state.innings.first().runs)
        assertTrue(state.innings.first().complete)
        assertEquals(2, state.innings.size)
    }

    @Test fun runOutAfterOddRunReplacesTheDismissedBatterAtTheirNewEnd() {
        val state = Cricket.calculate(config, listOf(ball(1, dismissal = Dismissal.RUN_OUT, dismissed = "A1"))).current
        assertEquals("A2", state.striker)
        assertEquals("A3", state.nonStriker)
        assertEquals(0, state.bowling.first().wickets)
    }

    @Test fun illegalDeliveriesDoNotEndOverAndBowlerCannotChangeMidOver() {
        val deliveries = List(5) { ball() } + ball(extra = Extra.WIDE) + ball(extra = Extra.NO_BALL)
        val state = Cricket.calculate(config, deliveries)
        assertEquals(5, state.current.legalBalls)
        assertEquals("B1", state.current.currentBowler)
        assertNotNull(Cricket.validate(config, state, ball(bowler = "B2")))
        val ended = Cricket.calculate(config, deliveries + ball())
        assertEquals(6, ended.current.legalBalls)
        assertEquals("", ended.current.currentBowler)
    }

    @Test fun manualOpenersAndIncomingBatterAreValidatedAndReplayed() {
        val cfg = config.copy(players1 = listOf("A1", "A2", "A3", "A4"), manualSelection = true)
        val opener = ball(1).copy(striker = "A4", nonStriker = "A2", powerOver = false)
        assertNull(Cricket.validate(cfg, Cricket.calculate(cfg, emptyList()), opener))
        val wicket = ball(dismissal = Dismissal.RUN_OUT, dismissed = "A4").copy(powerOver = false)
        val deliveries = listOf(opener, wicket)
        val pending = Cricket.calculate(cfg, deliveries)
        assertEquals("A2", pending.current.striker)
        assertEquals("", pending.current.nonStriker)
        val next = ball(2).copy(striker = "A2", nonStriker = "A3", powerOver = false)
        assertNull(Cricket.validate(cfg, pending, next))
        assertNotNull(Cricket.validate(cfg, pending, next.copy(nonStriker = "A4")))
        val updated = Cricket.calculate(cfg, deliveries + next)
        assertEquals("A3", updated.current.nonStriker)
        assertEquals(2, updated.current.batting.first { it.name == "A2" }.runs)
        assertEquals("", Cricket.calculate(cfg, deliveries).current.nonStriker)
    }

    @Test fun powerOverCanBeChosenLaterAndLockedAcrossIllegalBalls() {
        val cfg = config.copy(manualSelection = true, powerOvers = emptySet())
        val opening = ball().copy(striker = "A3", nonStriker = "A1", powerOver = false)
        val firstOver = listOf(opening) + List(5) { ball().copy(powerOver = false) }
        val started = Cricket.calculate(cfg, firstOver)
        val wide = ball(extra = Extra.WIDE, bowler = "B2").copy(powerOver = true)
        assertNull(Cricket.validate(cfg, started, wide))
        val current = Cricket.calculate(cfg, firstOver + wide)
        assertTrue(current.current.powerOver!!)
        assertEquals(2, current.current.runs)
        assertNotNull(Cricket.validate(cfg, current, ball(bowler = "B2").copy(powerOver = false)))
        val wicket = ball(dismissal = Dismissal.BOWLED, dismissed = current.current.striker, bowler = "B2").copy(powerOver = true)
        assertNull(Cricket.validate(cfg, current, wicket))
        assertEquals(-3, Cricket.calculate(cfg, firstOver + wide + wicket).current.runs)
        assertNull(Cricket.calculate(cfg, firstOver).current.powerOver)
    }

    @Test fun onlyOnePowerOverCanBeChosenPerInnings() {
        val cfg = config.copy(overs = 3, manualSelection = true, powerOvers = emptySet())
        val opening = ball().copy(striker = "A3", nonStriker = "A1", powerOver = false)
        val firstOver = listOf(opening) + List(5) { ball().copy(powerOver = false) }
        val afterNormalOver = Cricket.calculate(cfg, firstOver)
        assertFalse(afterNormalOver.current.powerOverUsed)

        val powerOver = listOf(ball(bowler = "B2").copy(powerOver = true)) +
            List(5) { ball(bowler = "B2").copy(powerOver = true) }
        val afterPowerOver = Cricket.calculate(cfg, firstOver + powerOver)
        assertTrue(afterPowerOver.current.powerOverUsed)
        assertNull(Cricket.validate(cfg, afterPowerOver, ball(bowler = "B1").copy(powerOver = false)))
        assertEquals("Only one power over is allowed per innings.",
            Cricket.validate(cfg, afterPowerOver, ball(bowler = "B1").copy(powerOver = true)))
    }

    @Test fun setupCanChooseSecondTeamToBatFirst() {
        val setup = MatchSetup("A", "B", "A1\nA2", "B1\nB2", "2", "", team2BatsFirst = true, manualSelection = true)
        val result = setup.validate().getOrThrow()
        assertEquals("B", result.team1)
        assertEquals(listOf("B1", "B2"), result.players1)
        assertTrue(result.manualSelection)
    }

    @Test fun manualSecondInningsAllowsDifferentOpenersAndPowerChoice() {
        val cfg = config.copy(overs = 1, powerOvers = emptySet(), manualSelection = true)
        val opening = ball(4).copy(striker = "A3", nonStriker = "A1", powerOver = true)
        val firstInnings = listOf(opening) + List(5) { ball().copy(powerOver = true) }
        val second = Cricket.calculate(cfg, firstInnings)
        assertEquals("", second.current.striker)
        assertTrue(second.innings.first().powerOverUsed)
        val chase = ball(2, bowler = "A2", innings = 1).copy(striker = "B3", nonStriker = "B1", powerOver = true)
        assertNull(Cricket.validate(cfg, second, chase))
        val state = Cricket.calculate(cfg, firstInnings + chase)
        assertEquals(4, state.current.runs)
        assertTrue(state.current.powerOverUsed)
        assertEquals("B3", state.current.striker)
        assertEquals(4, state.current.batting.first { it.name == "B3" }.runs)
    }
}
