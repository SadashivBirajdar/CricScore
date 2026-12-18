package com.sadashiv.cricscore.domain

data class CommentaryBall(val number: String, val description: String)

enum class BallHighlight { NORMAL, WIDE, NO_BALL, FOUR, SIX, WICKET }

data class BallMarker(val symbol: String, val highlight: BallHighlight)

data class OverSummary(
    val innings: Int,
    val team: String,
    val over: Int,
    val runs: Int,
    val wickets: Int,
    val overRuns: Int,
    val balls: List<BallMarker>,
    val batters: List<Batting>,
    val bowler: Bowling,
    val powerOver: Boolean
)

sealed interface TimelineItem {
    data class Ball(
        val innings: Int, val commentary: CommentaryBall, val bowler: String, val batter: String,
        val marker: BallMarker, val score: Int, val wickets: Int, val change: Int
    ) : TimelineItem
    data class Over(val summary: OverSummary) : TimelineItem
}

object MatchTimeline {
    fun build(config: MatchConfig, deliveries: List<Delivery>): List<TimelineItem> {
        val result = mutableListOf<TimelineItem>()
        val prefix = mutableListOf<Delivery>()
        var overStart = 0
        val overBalls = mutableListOf<BallMarker>()
        for (ball in deliveries) {
            val before = Cricket.calculate(config, prefix)
            val current = before.innings[ball.innings]
            val batter = current.striker.ifEmpty { ball.striker }.ifEmpty { "batter" }
            val power = current.powerOver ?: if (config.manualSelection) ball.powerOver == true
                else current.legalBalls / 6 + 1 in config.powerOvers
            if (current.legalBalls % 6 == 0 && current.currentBowler.isEmpty()) {
                overStart = current.runs
                overBalls.clear()
            }
            val legal = ball.extra != Extra.WIDE && ball.extra != Extra.NO_BALL
            val number = "${current.legalBalls / 6}.${current.legalBalls % 6 + 1}"
            prefix.add(ball)
            val after = Cricket.calculate(config, prefix).innings[ball.innings]
            val change = after.runs - current.runs
            val marker = BallMarker(symbol(ball, change), highlight(ball))
            result.add(TimelineItem.Ball(ball.innings, CommentaryBall(number, describe(ball, batter, power, change)),
                ball.bowler, batter, marker, after.runs, after.wickets, change))
            overBalls.add(marker)
            if (legal && after.legalBalls % 6 == 0) {
                val names = listOf(after.striker, after.nonStriker).filter { it.isNotEmpty() }.toSet()
                result.add(TimelineItem.Over(OverSummary(
                    ball.innings, after.team, after.legalBalls / 6, after.runs, after.wickets,
                    after.runs - overStart, overBalls.toList(),
                    after.batting.filter { it.name in names }.map { it.copy() },
                    after.bowling.first { it.name == ball.bowler }.copy(), power
                )))
            }
        }
        return result.asReversed()
    }

    private fun highlight(ball: Delivery): BallHighlight = when {
        ball.dismissal != Dismissal.NONE -> BallHighlight.WICKET
        ball.extra == Extra.WIDE -> BallHighlight.WIDE
        ball.extra == Extra.NO_BALL -> BallHighlight.NO_BALL
        ball.extra == Extra.NONE && ball.runs == 4 -> BallHighlight.FOUR
        ball.extra == Extra.NONE && ball.runs == 6 -> BallHighlight.SIX
        else -> BallHighlight.NORMAL
    }

    private fun describe(ball: Delivery, batter: String, power: Boolean, change: Int): String {
        val runs = when (ball.extra) {
            Extra.NONE -> when (ball.runs) { 0 -> "no run"; 1 -> "1 run"; else -> "${ball.runs} runs" }
            Extra.WIDE -> if (ball.runs == 0) "wide" else "wide, ${ball.runs} additional ${if (ball.runs == 1) "run" else "runs"}"
            Extra.NO_BALL -> if (ball.runs == 0) "no-ball" else "no-ball, ${ball.runs} ${if (ball.runs == 1) "run" else "runs"}"
            Extra.BYE -> "${ball.runs} ${if (ball.runs == 1) "bye" else "byes"}"
            Extra.LEG_BYE -> "${ball.runs} leg ${if (ball.runs == 1) "bye" else "byes"}"
        }
        val wicket = if (ball.dismissal == Dismissal.NONE) "" else
            ", ${ball.dismissed} ${ball.dismissal.name.replace('_', ' ').lowercase()}"
        val powerNote = if (power) " (power over: ${if (change > 0) "+" else ""}$change team runs)" else ""
        return "${ball.bowler} to $batter, $runs$wicket$powerNote"
    }

    private fun symbol(ball: Delivery, change: Int): String {
        val extra = when (ball.extra) {
            Extra.NONE -> ""
            Extra.WIDE -> "wd"
            Extra.NO_BALL -> "nb"
            Extra.BYE -> "b"
            Extra.LEG_BYE -> "lb"
        }
        val wicket = if (ball.dismissal == Dismissal.NONE) "" else "W"
        return "$change$extra$wicket"
    }
}
