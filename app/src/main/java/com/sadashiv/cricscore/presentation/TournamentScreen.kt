package com.sadashiv.cricscore.presentation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sadashiv.cricscore.domain.PlayerStats
import com.sadashiv.cricscore.domain.TournamentStats
import java.util.Locale

private enum class Metric(val label: String) {
    RUNS("Most runs"), HIGH_SCORE("Highest score"), BATTING_AVERAGE("Batting average"),
    BATTING_STRIKE_RATE("Batting strike rate"), FOURS("Most fours"), SIXES("Most sixes"),
    FIFTIES("Most fifties"), HUNDREDS("Most hundreds"), WICKETS("Most wickets"),
    BEST_BOWLING("Best bowling figures"), ECONOMY("Bowling economy"),
    BOWLING_AVERAGE("Bowling average"), BOWLING_STRIKE_RATE("Bowling strike rate")
}

@Composable
fun TournamentScreen(tournaments: List<TournamentStats>, selected: TournamentStats?,
                     ranking: Boolean, onSelect: (String) -> Unit) {
    Text(if (ranking) "Rankings" else "Tournament stats", style = MaterialTheme.typography.headlineSmall)
    if (tournaments.isEmpty() || selected == null) {
        CricketLogo(80, decorative = true)
        Text("Create a match and assign a tournament to see its statistics.")
        return
    }
    Text("Tournament", style = MaterialTheme.typography.titleSmall)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tournaments.forEach { tournament ->
            FilterChip(selected = selected.tournament == tournament.tournament,
                onClick = { onSelect(tournament.tournament) }, label = { Text(tournament.tournament) })
        }
    }
    Text("${selected.completedMatches} completed ${if (selected.completedMatches == 1) "match" else "matches"} · Live matches excluded")
    if (ranking) RankingContent(selected.players) else StatsContent(selected.players)
}

@Composable
private fun StatsContent(players: List<PlayerStats>) {
    var metricName by rememberSaveable { mutableStateOf(Metric.RUNS.name) }
    var expanded by remember { mutableStateOf(false) }
    val metric = Metric.valueOf(metricName)
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text(metric.label + " ▾") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Metric.entries.forEach { item ->
                DropdownMenuItem(text = { Text(item.label) }, onClick = { metricName = item.name; expanded = false })
            }
        }
    }
    val eligible = players.filter {
        when (metric) {
            Metric.RUNS, Metric.HIGH_SCORE, Metric.FOURS, Metric.SIXES, Metric.FIFTIES, Metric.HUNDREDS -> it.battingInnings > 0
            Metric.BATTING_AVERAGE -> it.dismissals > 0
            Metric.BATTING_STRIKE_RATE -> it.ballsFaced >= 12
            Metric.WICKETS, Metric.BEST_BOWLING -> it.bowlingInnings > 0
            Metric.ECONOMY -> it.ballsBowled >= 6
            Metric.BOWLING_AVERAGE, Metric.BOWLING_STRIKE_RATE -> it.wickets > 0
        }
    }
    when (metric) {
        Metric.BATTING_STRIKE_RATE -> Text("Minimum 12 balls faced.", style = MaterialTheme.typography.bodySmall)
        Metric.ECONOMY -> Text("Minimum 6 legal balls bowled.", style = MaterialTheme.typography.bodySmall)
        Metric.BATTING_AVERAGE -> Text("Requires at least one dismissal; not-outs are excluded from the divisor.", style = MaterialTheme.typography.bodySmall)
        Metric.BOWLING_AVERAGE, Metric.BOWLING_STRIKE_RATE -> Text("Requires at least one bowler-credited wicket.", style = MaterialTheme.typography.bodySmall)
        else -> Unit
    }
    val sorted = eligible.sortedWith(
        compareBy<PlayerStats> { valueForSort(metric, it) }
            .thenBy { if (metric == Metric.BEST_BOWLING) it.bestRuns else 0 }
            .thenBy { it.name.lowercase(Locale.ROOT) }
            .thenBy { it.team.lowercase(Locale.ROOT) }
    )
    if (sorted.isEmpty()) Text("No qualifying statistics yet.")
    sorted.forEachIndexed { index, player ->
        LeaderRow(index + 1, player, valueForDisplay(metric, player),
            if (player.battingInnings > 0 && metric.ordinal <= Metric.HUNDREDS.ordinal)
                "${player.battingInnings} innings" else "${player.bowlingInnings} innings")
    }
}

private fun valueForSort(metric: Metric, p: PlayerStats): Double = when (metric) {
    Metric.RUNS -> -p.runs.toDouble()
    Metric.HIGH_SCORE -> -p.highestScore.toDouble()
    Metric.BATTING_AVERAGE -> -requireNotNull(p.battingAverage)
    Metric.BATTING_STRIKE_RATE -> -requireNotNull(p.strikeRate)
    Metric.FOURS -> -p.fours.toDouble()
    Metric.SIXES -> -p.sixes.toDouble()
    Metric.FIFTIES -> -p.fifties.toDouble()
    Metric.HUNDREDS -> -p.hundreds.toDouble()
    Metric.WICKETS -> -p.wickets.toDouble()
    Metric.BEST_BOWLING -> -p.bestWickets.toDouble()
    Metric.ECONOMY -> requireNotNull(p.economy)
    Metric.BOWLING_AVERAGE -> requireNotNull(p.bowlingAverage)
    Metric.BOWLING_STRIKE_RATE -> requireNotNull(p.bowlingStrikeRate)
}

private fun valueForDisplay(metric: Metric, p: PlayerStats): String = when (metric) {
    Metric.RUNS -> "${p.runs}"
    Metric.HIGH_SCORE -> "${p.highestScore}"
    Metric.BATTING_AVERAGE -> decimal(requireNotNull(p.battingAverage))
    Metric.BATTING_STRIKE_RATE -> decimal(requireNotNull(p.strikeRate))
    Metric.FOURS -> "${p.fours}"
    Metric.SIXES -> "${p.sixes}"
    Metric.FIFTIES -> "${p.fifties}"
    Metric.HUNDREDS -> "${p.hundreds}"
    Metric.WICKETS -> "${p.wickets}"
    Metric.BEST_BOWLING -> "${p.bestWickets}/${p.bestRuns}"
    Metric.ECONOMY -> decimal(requireNotNull(p.economy))
    Metric.BOWLING_AVERAGE -> decimal(requireNotNull(p.bowlingAverage))
    Metric.BOWLING_STRIKE_RATE -> decimal(requireNotNull(p.bowlingStrikeRate))
}

@Composable
private fun RankingContent(players: List<PlayerStats>) {
    var bowlers by rememberSaveable { mutableStateOf(false) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !bowlers, onClick = { bowlers = false }, label = { Text("Batters") })
        FilterChip(selected = bowlers, onClick = { bowlers = true }, label = { Text("Bowlers") })
    }
    Text(if (bowlers)
        "Points = wickets × 25 + max(0, 12 − economy) × 2. Minimum 6 legal balls."
    else "Points = runs + strike rate ÷ 10. Minimum 12 balls faced.",
        style = MaterialTheme.typography.bodyMedium)
    Text("Custom tournament points, not official ratings. Ties are ordered by name, then team.",
        style = MaterialTheme.typography.bodySmall)
    val ranked = players.filter { if (bowlers) it.bowlingPoints != null else it.battingPoints != null }
        .sortedWith(compareByDescending<PlayerStats> { if (bowlers) it.bowlingPoints else it.battingPoints }
            .thenBy { it.name.lowercase(Locale.ROOT) }.thenBy { it.team.lowercase(Locale.ROOT) })
    if (ranked.isEmpty()) Text("No qualifying players yet.")
    ranked.forEachIndexed { index, player ->
        val points = if (bowlers) requireNotNull(player.bowlingPoints) else requireNotNull(player.battingPoints)
        val detail = if (bowlers) "${player.wickets} wickets · Econ ${decimal(requireNotNull(player.economy))}"
            else "${player.runs} runs · SR ${decimal(requireNotNull(player.strikeRate))}"
        LeaderRow(index + 1, player, "${decimal(points)} pts", detail)
    }
}

@Composable
private fun LeaderRow(position: Int, player: PlayerStats, value: String, detail: String) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("$position", fontWeight = FontWeight.Bold)
            Column(Modifier.weight(1f)) {
                Text(player.name, fontWeight = FontWeight.SemiBold)
                Text("${player.team} · $detail", style = MaterialTheme.typography.bodySmall)
            }
            Text(value, fontWeight = FontWeight.Bold)
        }
    }
}

private fun decimal(value: Double) = String.format(Locale.getDefault(), "%.2f", value)
