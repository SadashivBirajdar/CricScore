package com.sadashiv.cricscore.domain

data class MatchSetup(
    val team1: String,
    val team2: String,
    val roster1: String,
    val roster2: String,
    val overs: String,
    val powerOvers: String,
    val tournament: String = "",
    val team2BatsFirst: Boolean = false,
    val manualSelection: Boolean = false,
    val tournamentId: String = "",
    val stage: MatchStage = MatchStage.LEAGUE
) {
    fun validate(): Result<MatchConfig> {
        val n = overs.toIntOrNull()
        val p1 = roster1.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val p2 = roster2.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val powerParts = if (powerOvers.isBlank()) emptyList() else powerOvers.split(",").map { it.trim() }
        val powerValues = powerParts.mapNotNull { it.toIntOrNull() }
        val error = when {
            team1.isBlank() || team2.isBlank() || team1.trim().equals(team2.trim(), true) -> "Enter two different team names."
            p1.size !in 2..11 || p2.size !in 2..11 -> "Each team needs 2 to 11 players."
            p1.map { it.lowercase() }.distinct().size != p1.size || p2.map { it.lowercase() }.distinct().size != p2.size -> "Player names must be unique within each team."
            n == null || n !in 1..50 -> "Enter 1 to 50 overs."
            powerValues.size != powerParts.size || powerValues.any { it !in 1..n } -> "Power overs must be comma-separated numbers within the innings."
            else -> null
        }
        return if (error != null) Result.failure(IllegalArgumentException(error))
        else Result.success(MatchConfig(
            if (team2BatsFirst) team2.trim() else team1.trim(),
            if (team2BatsFirst) team1.trim() else team2.trim(),
            if (team2BatsFirst) p2 else p1,
            if (team2BatsFirst) p1 else p2,
            requireNotNull(n), powerValues.toSet(),
            tournament.trim().ifEmpty { "Unassigned" }, manualSelection, tournamentId, stage))
    }
}
