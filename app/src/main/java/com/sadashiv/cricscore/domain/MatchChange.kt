package com.sadashiv.cricscore.domain

sealed interface MatchChange {
    fun applyTo(current: SavedMatch): SavedMatch

    data class SetTournament(val name: String) : MatchChange {
        override fun applyTo(current: SavedMatch): SavedMatch =
            current.copy(config = current.config.copy(tournament = name))
    }

    data class ResolvePlayoffTie(val base: SavedMatch, val winner: String) : MatchChange {
        override fun applyTo(current: SavedMatch): SavedMatch {
            val config = current.config
            val score = Cricket.calculate(config, current.deliveries)
            require(config.stage != MatchStage.LEAGUE && current.deliveries == base.deliveries &&
                config.tieWinner == base.config.tieWinner && score.isTie && winner in listOf(config.team1, config.team2)) {
                "Only a completed, tied playoff can be decided by a tie-break."
            }
            return current.copy(config = config.copy(tieWinner = winner))
        }
    }

    data class RecordDelivery(val base: SavedMatch, val ball: Delivery) : MatchChange {
        override fun applyTo(current: SavedMatch): SavedMatch {
            require(current.deliveries.size >= base.deliveries.size &&
                current.deliveries.take(base.deliveries.size) == base.deliveries) {
                "Earlier deliveries changed. Review the latest score before recording."
            }
            val before = Cricket.calculate(base.config, base.deliveries)
            val latest = Cricket.calculate(current.config, current.deliveries)
            val beforeStriker = before.current.striker.ifEmpty { ball.striker }
            val beforeNonStriker = before.current.nonStriker.ifEmpty { ball.nonStriker }
            val latestStriker = latest.current.striker.ifEmpty { ball.striker }
            val latestNonStriker = latest.current.nonStriker.ifEmpty { ball.nonStriker }
            require(before.innings.size == latest.innings.size &&
                beforeStriker == latestStriker && beforeNonStriker == latestNonStriker) {
                "The batters or innings changed. Review the latest score before recording."
            }
            requireValid(current.config, latest, ball)
            return current.copy(deliveries = current.deliveries + ball)
        }
    }

    data class Undo(val base: SavedMatch) : MatchChange {
        override fun applyTo(current: SavedMatch): SavedMatch {
            require(current.deliveries == base.deliveries && current.deliveries.isNotEmpty()) {
                "The last delivery changed. Review the latest score before undoing."
            }
            return current.copy(deliveries = current.deliveries.dropLast(1), config = current.config.copy(tieWinner = ""))
        }
    }

    data class EditLast(val base: SavedMatch, val expected: Delivery, val replacement: Delivery) : MatchChange {
        override fun applyTo(current: SavedMatch): SavedMatch {
            require(current.deliveries == base.deliveries && current.deliveries.lastOrNull() == expected) {
                "The last delivery changed. Open the editor again."
            }
            val previous = current.deliveries.dropLast(1)
            requireValid(current.config, Cricket.calculate(current.config, previous), replacement)
            return current.copy(deliveries = previous + replacement, config = current.config.copy(tieWinner = ""))
        }
    }
}

private fun requireValid(config: MatchConfig, state: MatchState, ball: Delivery) {
    val error = Cricket.validate(config, state, ball)
    require(error == null) { error ?: "Invalid delivery." }
}
