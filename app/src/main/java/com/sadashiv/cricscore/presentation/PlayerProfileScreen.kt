package com.sadashiv.cricscore.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sadashiv.cricscore.domain.*
import java.util.Locale

@Composable
internal fun PlayerProfileScreen(player: PlayerProfile, teamScope: String?, matches: List<SavedMatch>) {
    var tab by rememberSaveable(player.id, player.name, teamScope) { mutableIntStateOf(0) }
    val stats = remember(player.name, teamScope, matches) {
        TournamentStatistics.calculatePlayer(player.name, teamScope, matches)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PlayerAvatar(player.name, player.logoUri, Modifier.size(88.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(player.name, style = MaterialTheme.typography.headlineSmall)
            if (player.role.isNotBlank()) Text(player.role, style = MaterialTheme.typography.bodyMedium)
        }
    }
    SecondaryTabRow(selectedTabIndex = tab) {
        listOf("Batting", "Bowling").forEachIndexed { index, label ->
            Tab(selected = index == tab, onClick = { tab = index }, text = { Text(label) })
        }
    }
    Text("Completed league and playoff matches only.", style = MaterialTheme.typography.bodySmall)
    if (stats.matchesPlayed == 0) Text("No completed matches yet.")
    fun decimal(value: Double?) = value?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "-"
    val rows = if (tab == 0) listOf(
        "Matches" to "${stats.matchesPlayed}",
        "Innings" to "${stats.battingInnings}",
        "Runs" to "${stats.runs}",
        "Balls" to "${stats.ballsFaced}",
        "Highest score" to "${stats.highestScore}",
        "Average" to decimal(stats.battingAverage),
        "Strike rate (SR)" to decimal(stats.strikeRate),
        "Scoring rate (runs/over)" to decimal(if (stats.ballsFaced > 0) stats.runs * 6.0 / stats.ballsFaced else null),
        "Not out" to "${stats.battingInnings - stats.dismissals}",
        "Fours" to "${stats.fours}", "Sixes" to "${stats.sixes}",
        "Fifties" to "${stats.fifties}", "Hundreds" to "${stats.hundreds}"
    ) else listOf(
        "Matches" to "${stats.matchesPlayed}", "Innings" to "${stats.bowlingInnings}",
        "Overs" to Cricket.overs(stats.ballsBowled), "Balls" to "${stats.ballsBowled}",
        "Runs conceded" to "${stats.runsConceded}", "Wickets" to "${stats.wickets}",
        "Best bowling" to if (stats.bowlingInnings == 0) "-" else "${stats.bestWickets}/${stats.bestRuns}",
        "Average" to decimal(stats.bowlingAverage), "Economy rate" to decimal(stats.economy),
        "Strike rate" to decimal(stats.bowlingStrikeRate)
    )
    OutlinedCard(Modifier.fillMaxWidth()) {
        rows.forEachIndexed { index, (label, value) ->
            if (index > 0) HorizontalDivider()
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(label, Modifier.weight(1f))
                Text(value, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}
