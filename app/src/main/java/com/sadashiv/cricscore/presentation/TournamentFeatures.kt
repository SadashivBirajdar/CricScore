package com.sadashiv.cricscore.presentation

import android.content.ActivityNotFoundException
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.sadashiv.cricscore.domain.MatchConfig
import com.sadashiv.cricscore.domain.MatchStage
import com.sadashiv.cricscore.domain.PlayoffFixture
import com.sadashiv.cricscore.domain.SavedMatch
import com.sadashiv.cricscore.domain.YouTubeVideo

@Composable
internal fun TournamentActions(ui: ScoreUiState, actions: ScoreViewModel) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var confirm by rememberSaveable { mutableStateOf("") }
    val cup = ui.managedTournament
    val legacy = ui.selectedTournament?.takeUnless { it.equals("Unassigned", true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !ui.busy, onClick = { name = ""; creating = true }) { Text("Add tournament") }
        if (cup == null && legacy != null) {
            OutlinedButton(enabled = !ui.busy, onClick = { actions.createTournament(legacy) }) {
                Text("Manage $legacy")
            }
        }
    }
    if (cup != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (cup.seeds.isEmpty()) {
                OutlinedButton(enabled = !ui.busy, onClick = { confirm = "seed:${cup.id}" }) { Text("Seed playoffs") }
            }
            TextButton(enabled = !ui.busy, onClick = { confirm = "delete:${cup.id}" }) { Text("Delete tournament") }
        }
    }
    ui.managedTournaments.filter { it.deleting }.forEach { deleting ->
        OutlinedButton(enabled = !ui.busy, onClick = { actions.deleteTournament(deleting.id) }) {
            Text("Resume deletion of ${deleting.name}")
        }
    }
    if (creating) AlertDialog(
        onDismissRequest = { creating = false },
        title = { Text("Add tournament") },
        text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
        confirmButton = {
            TextButton(enabled = name.trim().length in 1..120, onClick = { creating = false; actions.createTournament(name) }) {
                Text("Add")
            }
        },
        dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } }
    )
    if (cup != null && confirm.substringAfter(':', "") == cup.id) {
        val seed = confirm.startsWith("seed:")
        AlertDialog(
            onDismissRequest = { confirm = "" },
            title = { Text(if (seed) "Seed playoffs for ${cup.name}?" else "Delete ${cup.name}?") },
            text = { Text(if (seed) "The top four league teams will be locked into the bracket. Finish and sync all league fixtures first."
                else "This permanently deletes the tournament and all its match scorecards, standings, player stats, and playoff results.") },
            confirmButton = {
                TextButton(enabled = !ui.busy, onClick = {
                    confirm = ""
                    if (seed) actions.seedPlayoffs(cup.id) else actions.deleteTournament(cup.id)
                }) { Text(if (seed) "Seed playoffs" else "Delete permanently") }
            },
            dismissButton = { TextButton(onClick = { confirm = "" }) { Text("Cancel") } }
        )
    }
}

@Composable
internal fun PlayoffBracket(fixtures: List<PlayoffFixture>, canSchedule: Boolean,
                            onSchedule: (MatchStage) -> Unit, onOpen: (Long) -> Unit) {
    Text("Playoff bracket", style = MaterialTheme.typography.titleLarge)
    if (fixtures.isEmpty()) {
        Text("The top four league teams advance once an admin seeds the playoffs.")
        return
    }
    val (semi1, semi2, final) = fixtures
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BracketCard(semi1, "#1", "#4", canSchedule, onSchedule, onOpen)
            BracketCard(semi2, "#2", "#3", canSchedule, onSchedule, onOpen)
        }
        Text("→", style = MaterialTheme.typography.headlineMedium)
        BracketCard(final, "Winner of SF1", "Winner of SF2", canSchedule, onSchedule, onOpen)
        Text("→", style = MaterialTheme.typography.headlineMedium)
        ElevatedCard(Modifier.width(156.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text("Champion", style = MaterialTheme.typography.titleSmall)
                Text(final.winner ?: "Winner of final")
            }
        }
    }
}

@Composable
private fun BracketCard(fixture: PlayoffFixture, firstLabel: String, secondLabel: String,
                        canSchedule: Boolean, onSchedule: (MatchStage) -> Unit, onOpen: (Long) -> Unit) {
    ElevatedCard(Modifier.width(196.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fixture.stage.label, style = MaterialTheme.typography.titleSmall)
            Text(fixture.first?.let { if (firstLabel.startsWith("#")) "$firstLabel $it" else it } ?: firstLabel)
            Text(fixture.second?.let { if (secondLabel.startsWith("#")) "$secondLabel $it" else it } ?: secondLabel)
            fixture.winner?.let { Text("Winner: $it", color = MaterialTheme.colorScheme.primary) }
            if (fixture.match != null) TextButton(onClick = { onOpen(fixture.match.id) }) { Text("View match") }
            else if (canSchedule && fixture.first != null && fixture.second != null) {
                TextButton(onClick = { onSchedule(fixture.stage) }) { Text("Set up fixture") }
            }
        }
    }
}

@Composable
internal fun PlayoffTieBreak(config: MatchConfig, busy: Boolean, onWinner: (String) -> Unit) {
    var winner by rememberSaveable { mutableStateOf("") }
    Text("Record the winner of the tie-break played outside this scorecard.")
    listOf(config.team1, config.team2).forEach { team ->
        OutlinedButton(enabled = !busy && config.tieWinner != team, onClick = { winner = team }) { Text("$team wins") }
    }
    if (winner.isNotEmpty()) AlertDialog(
        onDismissRequest = { winner = "" },
        title = { Text("Confirm tie-break winner") },
        text = { Text("Advance $winner from the ${config.stage.label.lowercase()}?") },
        confirmButton = { TextButton(onClick = { onWinner(winner); winner = "" }) { Text("Confirm") } },
        dismissButton = { TextButton(onClick = { winner = "" }) { Text("Cancel") } }
    )
}

@Composable
internal fun MatchVideo(match: SavedMatch, canPublish: Boolean, busy: Boolean,
                        onPublish: (String) -> Unit, onError: (String) -> Unit) {
    val videoId = match.videoId
    val uriHandler = LocalUriHandler.current
    if (YouTubeVideo.isValidId(videoId)) {
        key(videoId) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().heightIn(min = 200.dp).aspectRatio(16f / 9f),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                request.isForMainFrame
                        }
                        loadUrl("https://www.youtube.com/embed/$videoId",
                            mapOf("Referer" to "https://${context.packageName}/"))
                    }
                },
                onRelease = { view -> view.destroy() }
            )
        }
        OutlinedButton(onClick = {
            try { uriHandler.openUri("https://www.youtube.com/watch?v=$videoId") }
            catch (_: ActivityNotFoundException) { onError("No app can open YouTube.") }
            catch (_: IllegalArgumentException) { onError("No app can open YouTube.") }
        }) { Text("Watch on YouTube") }
    } else {
        Text("No live video has been published for this match.")
    }
    if (canPublish) {
        var link by rememberSaveable(match.id, videoId) { mutableStateOf("") }
        Text("Start a public or unlisted broadcast in YouTube Live, then share its link here.")
        OutlinedTextField(link, { link = it }, label = { Text("YouTube Live URL or video ID") },
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && link.isNotBlank(), onClick = { onPublish(link) }) { Text("Publish video") }
            if (videoId.isNotEmpty()) OutlinedButton(enabled = !busy, onClick = { onPublish("") }) { Text("Remove video") }
        }
    }
}
