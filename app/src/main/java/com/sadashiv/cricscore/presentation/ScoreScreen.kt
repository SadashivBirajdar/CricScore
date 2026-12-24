package com.sadashiv.cricscore.presentation

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sadashiv.cricscore.R
import com.sadashiv.cricscore.data.PlayerPhoto
import com.sadashiv.cricscore.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScoreApp(viewModel: ScoreViewModel) {
    val ui by viewModel.state.collectAsStateWithLifecycle()
    val canEdit = (ui.cloudEnabled || ui.demoEnabled) && ui.approved
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbar.showSnackbar(it) }
    }
    val backScreen = when (ui.screen) {
            Screen.MATCH -> Screen.MATCHES
            Screen.SETUP -> if (ui.playoffSetup == null) Screen.MATCHES else Screen.STANDINGS
            Screen.PLAYER_EDITOR -> Screen.PLAYERS
            Screen.PLAYER_PROFILE -> ui.profileBack
            Screen.TEAM_DETAIL -> Screen.TEAMS
            Screen.TEAM_CREATE -> Screen.TEAMS
            Screen.TEAM_ADD_PLAYER -> Screen.TEAM_DETAIL
            Screen.ADMIN -> Screen.ACCOUNT
            else -> Screen.HOME
    }
    BackHandler(enabled = ui.screen != Screen.HOME) {
        viewModel.navigate(backScreen)
    }
    var matchTab by rememberSaveable(ui.selectedId) { mutableIntStateOf(0) }
    val tabs = listOf(
        Triple(Screen.HOME, "Home", R.drawable.ic_nav_home),
        Triple(Screen.MATCHES, "Matches", R.drawable.ic_nav_matches),
        Triple(Screen.TEAMS, "Teams", R.drawable.ic_nav_teams)
    )
    val scrollState = key(ui.screen, if (ui.screen == Screen.MATCH) matchTab else 0) { rememberScrollState() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        Column {
            TopAppBar(title = {
                if (ui.screen == Screen.HOME) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CricketLogo(38, decorative = true)
                        Text("CricScore", fontWeight = FontWeight.Bold)
                    }
                } else {
                    val title = when (ui.screen) {
                        Screen.MATCH -> ui.selected?.let { "${it.match.config.team1} vs ${it.match.config.team2}" } ?: "Match"
                        Screen.MATCHES -> "Matches"
                        Screen.SETUP -> "New match"
                        Screen.PLAYERS -> "Players"
                        Screen.PLAYER_EDITOR -> if (ui.editingPlayerId == 0L) "Add player" else "Edit player"
                        Screen.PLAYER_PROFILE -> "Player profile"
                        Screen.TEAMS -> "Teams"
                        Screen.TEAM_CREATE -> "New team"
                        Screen.TEAM_DETAIL -> ui.selectedTeam
                        Screen.TEAM_ADD_PLAYER -> "Add player to ${ui.selectedTeam}"
                        Screen.STATS -> "Stats"
                        Screen.RANKING -> "Ranking"
                        Screen.STANDINGS -> "Tournaments"
                        Screen.ACCOUNT -> "Scorer / admin login"
                        Screen.ADMIN -> "Manage scorers"
                        Screen.HOME -> "CricScore"
                    }
                    ToolbarTitle(title)
                }
            }, navigationIcon = {
                if (ui.screen != Screen.HOME) IconButton(onClick = { viewModel.navigate(backScreen) }) {
                    Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                }
            }, actions = {
                if (canEdit && ui.screen == Screen.PLAYERS) IconButton(enabled = !ui.busy && ui.loadError == null,
                    onClick = { viewModel.openPlayerEditor() }) {
                        Icon(painterResource(R.drawable.ic_add), contentDescription = "Add player")
                }
                if (ui.screen == Screen.HOME) {
                    var menu by remember { mutableStateOf(false) }
                    Box {
                    IconButton(onClick = { menu = true }) { Icon(painterResource(R.drawable.ic_more), contentDescription = "More options") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Scorer / admin login") },
                            onClick = { menu = false; viewModel.navigate(Screen.ACCOUNT) })
                        if (ui.admin && ui.cloudEnabled) DropdownMenuItem(text = { Text("Manage scorers") },
                            onClick = { menu = false; viewModel.navigate(Screen.ADMIN) })
                    }
                    }
                }
            }, colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh))
            if (ui.screen == Screen.MATCH && ui.selected != null) {
                val labels = listOf("Live", "Scorecard", "Squads", "Overs") +
                    if (ui.cloudEnabled) listOf("Video") else emptyList()
                PrimaryScrollableTabRow(selectedTabIndex = matchTab, edgePadding = 0.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    labels.forEachIndexed { index, label ->
                        Tab(selected = matchTab == index, onClick = { matchTab = index },
                            text = { Text(label, maxLines = 1, softWrap = false) })
                    }
                }
            }
        }
    }, bottomBar = {
        NavigationBar {
            tabs.forEach { (screen, label, icon) ->
                val activeScreen = when (ui.screen) {
                    Screen.MATCH -> Screen.MATCHES
                    Screen.SETUP -> Screen.MATCHES
                    Screen.PLAYER_EDITOR -> Screen.PLAYERS
                    Screen.PLAYER_PROFILE -> if (ui.profileBack == Screen.MATCH) Screen.MATCHES else Screen.PLAYERS
                    Screen.TEAM_CREATE, Screen.TEAM_DETAIL, Screen.TEAM_ADD_PLAYER -> Screen.TEAMS
                    else -> ui.screen
                }
                NavigationBarItem(selected = activeScreen == screen, onClick = { viewModel.navigate(screen) },
                    icon = { Icon(painterResource(icon), contentDescription = null) },
                    label = { Text(label) })
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(scrollState).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (ui.loadError != null) {
                Text(ui.loadError!!, color = MaterialTheme.colorScheme.error)
            }
            if (ui.cloudEnabled && ui.fromCache == true) {
                Text("Offline or connecting: showing cached scores, which may be out of date.",
                    color = MaterialTheme.colorScheme.error)
            }
            when (ui.screen) {
                Screen.HOME -> {
                    Text(when {
                        ui.demoEnabled -> "Local demo · scores are not shared"
                        ui.cloudEnabled -> "Live cricket scoring"
                        else -> "Local scores · Firebase not configured · view only"
                    },
                    style = MaterialTheme.typography.titleMedium)
                    if (canEdit) Button(enabled = ui.loadError == null, onClick = { viewModel.navigate(Screen.SETUP) }) { Text("New match") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeNavigationCard("Tournaments", R.drawable.ic_nav_matches, Modifier.weight(1f)) {
                            viewModel.navigate(Screen.STANDINGS)
                        }
                        HomeNavigationCard("Players", R.drawable.ic_nav_players, Modifier.weight(1f)) {
                            viewModel.navigate(Screen.PLAYERS)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HomeNavigationCard("Stats", R.drawable.ic_nav_stats, Modifier.weight(1f)) {
                            viewModel.navigate(Screen.STATS)
                        }
                        HomeNavigationCard("Ranking", R.drawable.ic_nav_ranking, Modifier.weight(1f)) {
                            viewModel.navigate(Screen.RANKING)
                        }
                    }
                    Text("Recent matches", style = MaterialTheme.typography.titleLarge)
                    if (ui.loading) Text("Loading matches...")
                    else if (ui.matches.isEmpty() && ui.loadError == null)
                        Text(if (canEdit) "No matches yet. Start one to begin scoring." else "No matches available yet.")
                    ui.matches.take(3).forEach { MatchCard(it, ui.teamLogos, viewModel::openMatch) }
                }
                Screen.MATCHES -> {
                    Text("Matches", style = MaterialTheme.typography.headlineSmall)
                    if (canEdit) Button(enabled = ui.loadError == null, onClick = { viewModel.navigate(Screen.SETUP) }) { Text("New match") }
                    if (ui.loading) Text("Loading matches...")
                    else if (ui.matches.isEmpty() && ui.loadError == null) Text("No matches yet.")
                    ui.matches.forEach { MatchCard(it, ui.teamLogos, viewModel::openMatch) }
                }
                Screen.STATS, Screen.RANKING -> TournamentScreen(ui.tournaments, ui.tournament,
                    ranking = ui.screen == Screen.RANKING, onSelect = viewModel::selectTournament)
                Screen.STANDINGS -> {
                    if (ui.admin && ui.cloudEnabled) TournamentActions(ui, viewModel)
                    StandingsScreen(ui.standings, ui.standing, ui.matches, ui.teamLogos,
                        viewModel::selectTournament, viewModel::openMatch) {
                        ui.managedTournament?.let { cup ->
                            PlayoffBracket(cup.bracket(ui.matches.map { it.match }), canEdit && !ui.busy,
                                viewModel::schedulePlayoff, viewModel::openMatch)
                        }
                    }
                }
                Screen.SETUP -> if (canEdit) {
                    val choices = if (ui.cloudEnabled) ui.managedTournaments.filter { !it.deleting && it.seeds.isEmpty() }
                        .map { it.name } else ui.tournaments.map { it.tournament }
                    key(ui.playoffSetup?.stage) {
                        SetupScreen(ui.players, ui.teams, choices, onBack = { viewModel.navigate(backScreen) },
                            onCreate = viewModel::createTeamMatch, busy = ui.busy || ui.loadError != null,
                            fixture = ui.playoffSetup, playoffTournament = ui.selectedTournament.orEmpty(),
                            allowLocalTournamentNames = !ui.cloudEnabled)
                    }
                } else Text("Scorer access is required.")
                Screen.PLAYERS -> PlayerScreen(ui.filteredPlayers, hasPlayers = ui.players.isNotEmpty(),
                    search = ui.playerSearch, onSearch = viewModel::searchPlayers,
                    onOpen = viewModel::openPlayerProfile,
                    onEdit = viewModel::openPlayerEditor, onDelete = viewModel::deletePlayer,
                    busy = ui.busy || ui.loadError != null, canEdit = canEdit)
                Screen.PLAYER_PROFILE -> ui.profilePlayer?.let { selected ->
                    val player = ui.players.firstOrNull { it.id == selected.id } ?: selected
                    PlayerProfileScreen(player, ui.profileTeamScope, ui.matches.map { it.match })
                }
                Screen.TEAMS -> TeamsScreen(ui.teams, ui.players, ui.teamLogos, ui.teamLogoError,
                    viewModel::openTeam, canEdit,
                    busy = ui.busy || ui.loadError != null, onRename = viewModel::renameTeam,
                    onDelete = viewModel::deleteTeam, onCreate = { viewModel.navigate(Screen.TEAM_CREATE) },
                    onSaveLogo = viewModel::saveTeamLogo, onLogoError = viewModel::reportError)
                Screen.TEAM_CREATE -> if (canEdit) {
                    CreateTeamScreen(ui.busy || ui.loadError != null, viewModel::createTeam) {
                        viewModel.navigate(Screen.TEAMS)
                    }
                } else Text("Scorer access is required.")
                Screen.TEAM_DETAIL -> TeamDetail(ui.selectedTeam, ui.teamLogos, ui.teamPlayers, canEdit,
                    busy = ui.busy || ui.loadError != null,
                    onBack = { viewModel.navigate(Screen.TEAMS) },
                    onAdd = { viewModel.navigate(Screen.TEAM_ADD_PLAYER) },
                    onRemove = { viewModel.removePlayerFromTeam(it.id, ui.selectedTeam) },
                    onDelete = { viewModel.deleteTeam(ui.selectedTeam) })
                Screen.TEAM_ADD_PLAYER -> if (canEdit) {
                    TeamPlayerPicker(ui.selectedTeam, ui.players, ui.busy || ui.loadError != null,
                        onBack = { viewModel.navigate(Screen.TEAM_DETAIL) },
                        onAssign = { viewModel.assignPlayerToTeam(it.id, ui.selectedTeam, it.team) })
                } else {
                    Text("Scorer access is required.")
                    OutlinedButton(onClick = { viewModel.navigate(Screen.TEAM_DETAIL) }) { Text("Back to team") }
                }
                Screen.ADMIN -> if (ui.admin) {
                    AdminScreen(ui, onApprove = viewModel::approveScorer, onReject = viewModel::rejectScorer,
                        onRevoke = viewModel::revokeScorer, onBack = { viewModel.navigate(Screen.HOME) })
                } else {
                    Text("Admin access is required.")
                    OutlinedButton(onClick = { viewModel.navigate(Screen.HOME) }) { Text("Back") }
                }
                Screen.ACCOUNT -> if (ui.cloudEnabled || ui.demoEnabled) AccountSection(ui, viewModel)
                    else Text("Firebase is not configured. Existing local scores remain available to view. Scorer and admin sign-in require a configured Firebase project.")
                Screen.PLAYER_EDITOR -> {
                    val player = ui.players.firstOrNull { it.id == ui.editingPlayerId }
                    if (!canEdit) {
                        Text("Scorer access is required.")
                        OutlinedButton(onClick = { viewModel.navigate(Screen.PLAYERS) }) { Text("Back to players") }
                    } else if (ui.editingPlayerId != 0L && player == null) {
                        Text("Player is no longer available.")
                        OutlinedButton(onClick = { viewModel.navigate(Screen.PLAYERS) }) { Text("Back to players") }
                    } else {
                        PlayerEditor(player, onBack = { viewModel.navigate(Screen.PLAYERS) },
                            onSave = viewModel::savePlayerFromEditor,
                            busy = ui.busy || ui.loadError != null || !canEdit)
                    }
                }
                Screen.MATCH -> if (ui.selected == null) {
                    Text(if (ui.loading) "Loading match..." else "Match is no longer available.")
                } else {
                    val selected = ui.selected!!
                    val config = selected.match.config
                    val cup = ui.managedTournaments.firstOrNull { it.id == config.tournamentId }
                    val locked = config.stage in listOf(MatchStage.SEMI_1, MatchStage.SEMI_2) &&
                        ui.matches.any { it.match.id == cup?.slots?.get(MatchStage.FINAL) }
                    if (matchTab == 4) {
                        MatchVideo(selected.match, ui.cloudEnabled && (ui.admin || ui.approved),
                            ui.busy, viewModel::publishVideo, viewModel::reportError)
                    } else {
                        if (matchTab == 0 && config.stage != MatchStage.LEAGUE) {
                            Text(config.stage.label, style = MaterialTheme.typography.titleMedium)
                            if (locked) Text("Semifinal result locked: the final has been scheduled.")
                            if (selected.score.isTie) {
                                config.tieWinner.takeIf { it.isNotEmpty() }?.let { Text("$it won the tie-break") }
                                if (canEdit && !locked) PlayoffTieBreak(config, ui.busy, viewModel::resolvePlayoffTie)
                            }
                        }
                        key(selected.match.id) {
                            MatchScreen(config, selected.match.deliveries, selected.score, selected.match.pendingSync,
                                ui.busy || ui.loadError != null, canEdit && !locked, matchTab,
                                onRecord = viewModel::recordDelivery, onUndo = viewModel::undo,
                                onPlayer = viewModel::openScorecardPlayer,
                                onTournament = viewModel::assignTournament, onEdit = viewModel::editLastDelivery,
                                tournamentChoices = if (ui.cloudEnabled) listOf("Unassigned") +
                                    ui.managedTournaments.filter { !it.deleting && it.seeds.isEmpty() }.map { it.name }
                                    else null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeNavigationCard(title: String, icon: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ElevatedCard(onClick = onClick, modifier = modifier) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun ToolbarTitle(title: String) {
    var fontSize by remember(title) { mutableIntStateOf(20) }
    Text(title, fontSize = fontSize.sp, lineHeight = (fontSize + 2).sp, fontWeight = FontWeight.SemiBold,
        maxLines = if (fontSize > 14) 1 else 2, overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (it.hasVisualOverflow && fontSize > 14) fontSize-- })
}

@Composable
private fun AccountSection(ui: ScoreUiState, viewModel: ScoreViewModel) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    if (ui.demoEnabled) Text("Local debug demo only. This login does not grant Firebase access or approve other scorers.",
        color = MaterialTheme.colorScheme.primary)
    if (ui.email == null) {
        Text("View scores without signing in, or sign in to your account.", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(password, { password = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = !ui.accountBusy, onClick = { viewModel.signIn(email, password); password = "" }) { Text("Sign in") }
            if (!ui.demoEnabled) OutlinedButton(enabled = !ui.accountBusy, onClick = { viewModel.register(email, password); password = "" }) { Text("Create account") }
        }
        if (!ui.demoEnabled) TextButton(enabled = !ui.accountBusy, onClick = { viewModel.resetPassword(email) }) { Text("Forgot password?") }
    } else {
        Text("${ui.email} · ${if (ui.admin) "Admin" else if (ui.approved) "Approved scorer" else "Viewer"}")
        OutlinedButton(onClick = viewModel::signOut) { Text("Sign out") }
        if (ui.admin) {
            OutlinedButton(enabled = !ui.busy, onClick = { confirmReset = true }) { Text("Reset default teams") }
        }
        if (ui.admin && !ui.demoEnabled) OutlinedButton(onClick = { viewModel.navigate(Screen.ADMIN) }) { Text("Manage scorers") }
        if (!ui.approved) {
            Text(if (ui.requestPending) "Scorer request pending admin approval." else "View only. Verify your email to request scorer access.")
            if (!ui.requestPending) {
                OutlinedButton(enabled = !ui.accountBusy, onClick = viewModel::requestScorer) { Text("Request scorer access") }
                TextButton(enabled = !ui.accountBusy, onClick = viewModel::resendVerification) { Text("Resend verification email") }
            }
        }
        if (ui.approved && !ui.demoEnabled) {
            OutlinedButton(enabled = !ui.busy, onClick = viewModel::importLocal) { Text("Import local data") }
            Text("Publishes local players and matches. Each local item is imported once from this installation.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
    ui.accessMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (confirmReset && ui.admin) {
        AlertDialog(onDismissRequest = { confirmReset = false },
            title = { Text("Reset default teams?") },
            text = { Text("Move all 56 default players back to their original teams, overriding manual assignments. Missing default teams and players will be recreated. Photos, roles, custom players, and match history will stay unchanged.") },
            confirmButton = {
                TextButton(enabled = !ui.busy, onClick = {
                    confirmReset = false
                    viewModel.restoreDefaultTeams()
                }) { Text("Reset teams") }
            },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("Cancel") } })
    }
}

@Composable
private fun AdminScreen(ui: ScoreUiState, onApprove: (String) -> Unit, onReject: (String) -> Unit,
                        onRevoke: (String) -> Unit, onBack: () -> Unit) {
    var pendingRevoke by remember { mutableStateOf<ScorerAccount?>(null) }
    Text("Manage scorers", style = MaterialTheme.typography.headlineSmall)
    OutlinedButton(onClick = onBack) { Text("Back") }
    ui.adminError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Text("Scorer requests", style = MaterialTheme.typography.titleMedium)
    if (ui.scorerRequests.isEmpty() && ui.adminError == null) Text("No pending requests.")
    ui.scorerRequests.forEach { account ->
        Text(account.email)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !ui.accountBusy, onClick = { onApprove(account.uid) }) { Text("Approve") }
            OutlinedButton(enabled = !ui.accountBusy, onClick = { onReject(account.uid) }) { Text("Reject") }
        }
    }
    Text("Approved scorers", style = MaterialTheme.typography.titleMedium)
    if (ui.approvedScorers.isEmpty() && ui.adminError == null) Text("No approved scorers.")
    ui.approvedScorers.forEach { account ->
        Text(account.email)
        OutlinedButton(enabled = !ui.accountBusy, onClick = { pendingRevoke = account }) { Text("Revoke") }
    }
    pendingRevoke?.let { account ->
        AlertDialog(onDismissRequest = { pendingRevoke = null }, title = { Text("Revoke scorer access?") },
            text = { Text("${account.email} will no longer be able to edit scores.") },
            confirmButton = {
                TextButton(enabled = !ui.accountBusy, onClick = { onRevoke(account.uid); pendingRevoke = null }) { Text("Revoke") }
            }, dismissButton = { TextButton(onClick = { pendingRevoke = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun CricketLogo(size: Int, decorative: Boolean = false) {
    Surface(modifier = Modifier.size(size.dp), shape = RoundedCornerShape(20),
        color = Color(0xFF103E36)) {
        Image(painter = painterResource(R.drawable.cricket),
            contentDescription = if (decorative) null else stringResource(R.string.cricket_logo_description),
            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun MatchCard(item: MatchPresentation, teamLogos: Map<String, String>, onOpen: (Long) -> Unit) {
    val match = item.match
    OutlinedCard(onClick = { onOpen(match.id) }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MatchTeam(match.config.team1, teamLogos, Modifier.weight(1f))
                Text("vs", style = MaterialTheme.typography.bodySmall)
                MatchTeam(match.config.team2, teamLogos, Modifier.weight(1f))
            }
            Text("${match.config.tournament} · ${match.config.stage.label}", style = MaterialTheme.typography.bodySmall)
            val score = item.score
            Text(score.result ?: "${score.current.team} ${score.current.runs}/${score.current.wickets} (${Cricket.overs(score.current.legalBalls)})")
        }
    }
}

@Composable
private fun MatchTeam(team: String, teamLogos: Map<String, String>, modifier: Modifier = Modifier) {
    val logoUri = teamLogos.entries.firstOrNull { it.key.equals(team, ignoreCase = true) }?.value.orEmpty()
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TeamLogo(team, logoUri, Modifier.size(40.dp))
        Text(team, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SetupScreen(players: List<PlayerProfile>, teams: List<String>, tournaments: List<String>, onBack: () -> Unit,
                        onCreate: (String, String, String, List<Long>, List<Long>, String, String, Boolean) -> Unit,
                        busy: Boolean, fixture: PlayoffFixture?, playoffTournament: String,
                        allowLocalTournamentNames: Boolean) {
    var team1 by rememberSaveable { mutableStateOf(fixture?.first.orEmpty()) }
    var team2 by rememberSaveable { mutableStateOf(fixture?.second.orEmpty()) }
    var roster1 by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var roster2 by rememberSaveable { mutableStateOf(listOf<Long>()) }
    var overs by rememberSaveable { mutableStateOf("20") }
    var tournament by rememberSaveable { mutableStateOf(if (fixture == null) "" else playoffTournament) }
    var team2First by rememberSaveable { mutableStateOf(false) }
    var playerCount by rememberSaveable { mutableStateOf("8") }
    val count = playerCount.toIntOrNull()
    val candidates1 = players.filter { team1.isNotEmpty() && it.team.trim().equals(team1, true) }
    val candidates2 = players.filter { team2.isNotEmpty() && it.team.trim().equals(team2, true) }
    Text(fixture?.stage?.label ?: "New match", style = MaterialTheme.typography.headlineSmall)
    if (fixture == null) {
        if (allowLocalTournamentNames) {
            OutlinedTextField(tournament, { tournament = it }, label = { Text("Tournament (optional)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
        } else {
            val unassigned = "Unassigned"
            TeamSelector(tournament.ifEmpty { unassigned }, { tournament = if (it == unassigned) "" else it },
                "Tournament (league match)", listOf(unassigned) + tournaments, !busy)
        }
        TeamSelector(team1, { team1 = it; roster1 = emptyList() }, "Team 1", teams, !busy)
        TeamSelector(team2, { team2 = it; roster2 = emptyList() }, "Team 2", teams, !busy)
    } else {
        Text("$tournament: $team1 vs $team2")
    }
    if (teams.isEmpty()) Text("Create teams and add players in the Teams tab.")
    OutlinedTextField(playerCount, { playerCount = it }, label = { Text("Players per team (2–11)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
    Text("Batting first")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = !team2First, onClick = { team2First = false }, label = { Text(team1.ifBlank { "Team 1" }) })
        FilterChip(selected = team2First, onClick = { team2First = true }, label = { Text(team2.ifBlank { "Team 2" }) })
    }
    if (count != null && count in 2..11) {
        MatchRosterPicker(team1, candidates1, count, roster1, !busy) { roster1 = it }
        MatchRosterPicker(team2, candidates2, count, roster2, !busy) { roster2 = it }
    }
    OutlinedTextField(overs, { overs = it }, label = { Text("Overs per innings (1–50)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
    Text("Overs are normal by default. You can choose one power over per innings.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBack) { Text("Back") }
        Button(enabled = !busy, onClick = {
            onCreate(team1, team2, playerCount, roster1, roster2, overs, tournament, team2First)
        }) { Text("Start match") }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TeamSelector(value: String, onChange: (String) -> Unit, label: String, teams: List<String>, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it && enabled && teams.isNotEmpty() }) {
        OutlinedTextField(value, {}, label = { Text(label) }, singleLine = true, enabled = enabled, readOnly = true,
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled),
            trailingIcon = {
                if (teams.isNotEmpty()) ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
            })
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            teams.forEach { team ->
                DropdownMenuItem(text = { Text(team) }, onClick = { onChange(team); expanded = false })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchRosterPicker(team: String, players: List<PlayerProfile>, count: Int, selected: List<Long>,
                              enabled: Boolean, onSelect: (List<Long>) -> Unit) {
    if (team.isBlank()) return
    when {
        players.size < count -> Text("$team has ${players.size} players; add ${count - players.size} in Teams.")
        players.size == count -> Text("$team: all $count registered players will play.")
        else -> {
            Text("$team: select $count playing members (${selected.count { id -> players.any { it.id == id } }}/$count)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                players.forEach { player ->
                    val chosen = player.id in selected
                    FilterChip(selected = chosen,
                        enabled = enabled && (chosen || selected.count { id -> players.any { it.id == id } } < count),
                        onClick = {
                            val valid = selected.filter { id -> players.any { it.id == id } }
                            onSelect(if (chosen) valid - player.id else valid + player.id)
                        }, label = { Text(player.name) })
                }
            }
        }
    }
}

@Composable
private fun CreateTeamScreen(busy: Boolean, onCreate: (String) -> Unit, onBack: () -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    Text("Create team", style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(name, { name = it }, label = { Text("Team name") },
        modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBack) { Text("Back") }
        Button(enabled = !busy && name.isNotBlank(), onClick = { onCreate(name) }) { Text("Create team") }
    }
}

@Composable
private fun StandingsScreen(
    tournaments: List<TournamentStandings>, selected: TournamentStandings?, matches: List<MatchPresentation>,
    teamLogos: Map<String, String>,
    onSelect: (String) -> Unit, onOpen: (Long) -> Unit, bracket: @Composable () -> Unit
) {
    if (tournaments.isEmpty()) {
        Text("No tournaments yet.")
        return
    }
    val table = selected ?: tournaments.first()
    TeamSelector(table.tournament, onSelect, "Tournament", tournaments.map { it.tournament }, true)
    Text("League standings", style = MaterialTheme.typography.titleLarge)
    Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        Row {
            Text("Team", Modifier.width(150.dp), fontWeight = FontWeight.Bold)
            listOf("P", "W", "L", "T", "Pts", "NRR").forEachIndexed { index, label ->
                Text(label, Modifier.width(if (index == 5) 80.dp else 42.dp), fontWeight = FontWeight.Bold)
            }
        }
        table.teams.forEach { team ->
            HorizontalDivider()
            Row(Modifier.padding(vertical = 8.dp)) {
                Text(team.team, Modifier.width(150.dp))
                val nrr = team.netRunRate?.let { String.format(java.util.Locale.ROOT, "%+.3f", it) } ?: "—"
                listOf("${team.played}", "${team.won}", "${team.lost}", "${team.tied}", "${team.points}", nrr)
                    .forEachIndexed { index, value -> Text(value, Modifier.width(if (index == 5) 80.dp else 42.dp)) }
            }
        }
    }
    Text("Win 2 points · Tie 1 point · Loss 0 points. NRR uses legal balls; all-out innings use the full scheduled overs.",
        style = MaterialTheme.typography.bodySmall)
    bracket()
    Text("Matches", style = MaterialTheme.typography.titleLarge)
    matches.filter { it.match.config.tournament.trim().equals(table.tournament.trim(), ignoreCase = true) }
        .forEach { MatchCard(it, teamLogos, onOpen) }
}

@Composable
private fun TeamsScreen(
    teams: List<String>,
    players: List<PlayerProfile>,
    teamLogos: Map<String, String>,
    logoError: String?,
    onOpen: (String) -> Unit,
    canEdit: Boolean,
    busy: Boolean,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onCreate: () -> Unit,
    onSaveLogo: (String, String) -> Unit,
    onLogoError: (String) -> Unit
) {
    var editing by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var newName by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val team = editing
        if (uri != null && team != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                onSaveLogo(team, uri.toString())
            } catch (error: SecurityException) {
                onLogoError("Could not access the selected image: ${error.localizedMessage ?: "permission denied"}")
            }
        }
    }
    Text("Teams", style = MaterialTheme.typography.headlineSmall)
    if (canEdit) Button(enabled = !busy, onClick = onCreate) { Text("Create team") }
    logoError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (teams.isEmpty()) Text("No teams yet.")
    teams.forEach { team ->
        val count = players.count { it.team.trim().equals(team, ignoreCase = true) }
        val logoUri = teamLogos.entries.firstOrNull { it.key.equals(team, ignoreCase = true) }?.value.orEmpty()
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(team) }.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TeamLogo(team, logoUri, Modifier.size(56.dp))
                    Column(Modifier.weight(1f)) {
                        Text(team, style = MaterialTheme.typography.titleMedium)
                        Text("$count ${if (count == 1) "player" else "players"}", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (canEdit) Row(Modifier.padding(start = 8.dp, bottom = 4.dp)) {
                    IconButton(enabled = !busy, onClick = { editing = team; newName = team }) {
                        Icon(painterResource(R.drawable.ic_edit), contentDescription = "Edit $team")
                    }
                    IconButton(enabled = !busy, onClick = { pendingDelete = team }) {
                        Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete $team")
                    }
                }
            }
        }
    }
    editing?.let { team ->
        AlertDialog(onDismissRequest = { editing = null }, title = { Text("Edit team") },
            text = { Column {
                OutlinedTextField(newName, { newName = it }, label = { Text("Team name") }, singleLine = true)
                val currentLogo = teamLogos.entries.firstOrNull { it.key.equals(team, ignoreCase = true) }?.value.orEmpty()
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = {
                        logoPicker.launch(arrayOf("image/jpeg", "image/png", "image/webp"))
                    }) { Text(if (currentLogo.isBlank()) "Add logo" else "Change logo") }
                    if (currentLogo.isNotBlank()) TextButton(enabled = !busy, onClick = {
                        onSaveLogo(team, "")
                    }) { Text("Remove logo") }
                }
                Text("Player assignments will be updated. Existing matches keep their original team names.",
                    style = MaterialTheme.typography.bodySmall)
            } },
            confirmButton = { TextButton(enabled = !busy && newName.isNotBlank(), onClick = {
                onRename(team, newName); editing = null
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } })
    }
    pendingDelete?.let { team ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("Delete team?") },
            text = { Text("Delete $team? Players remain registered without a team; existing matches will not change.") },
            confirmButton = { TextButton(enabled = !busy, onClick = { onDelete(team); pendingDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } })
    }
}

@Composable
private fun TeamLogo(team: String, uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val customImage by produceState<android.graphics.Bitmap?>(initialValue = null, uri) {
        if (uri.isNotBlank()) {
            value = withContext(Dispatchers.IO) {
                try {
                    loadTeamLogo(context, uri)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    null
                }
            }
        } else {
            value = null
        }
    }
    val defaultTeam = team.trim().lowercase(java.util.Locale.ROOT)
        .removePrefix("presidential ").trim()
    val fallback = when (defaultTeam) {
        "royals" -> R.drawable.team_logo_royals
        "phoenix" -> R.drawable.team_logo_phoenix
        "mavericks" -> R.drawable.team_logo_mavericks
        "lions" -> R.drawable.team_logo_lions
        "knights" -> R.drawable.team_logo_knights
        "kingsmen" -> R.drawable.team_logo_kingsmen
        "warrior" -> R.drawable.team_logo_warrior
        else -> null
    }
    if (customImage != null) {
        Image(customImage!!.asImageBitmap(), contentDescription = "$team logo",
            modifier = modifier, contentScale = ContentScale.Crop)
    } else if (fallback != null) {
        Image(painterResource(fallback), contentDescription = "$team logo", modifier = modifier,
            contentScale = ContentScale.Crop)
    } else {
        Surface(modifier = modifier, shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box(contentAlignment = Alignment.Center) {
                Text(team.take(1).uppercase(), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

private fun loadTeamLogo(context: android.content.Context, value: String): android.graphics.Bitmap? {
    val uri = Uri.parse(value)
    fun openStream() = if (uri.scheme == "https" || uri.scheme == "http") {
        java.net.URL(value).openConnection().apply {
            connectTimeout = 10_000
            readTimeout = 10_000
        }.getInputStream()
    } else {
        context.contentResolver.openInputStream(uri)
            ?: error("Could not read team logo.")
    }
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
    var sampleSize = 1
    while (bounds.outWidth / sampleSize > 512 || bounds.outHeight / sampleSize > 512) {
        sampleSize *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return openStream().use { BitmapFactory.decodeStream(it, null, options) }
}

@Composable
private fun TeamDetail(team: String, teamLogos: Map<String, String>, players: List<PlayerProfile>, canEdit: Boolean, busy: Boolean,
                       onBack: () -> Unit, onAdd: () -> Unit, onRemove: (PlayerProfile) -> Unit, onDelete: () -> Unit) {
    var pendingRemoval by remember { mutableStateOf<PlayerProfile?>(null) }
    var pendingDelete by remember { mutableStateOf(false) }
    TeamLogo(team, teamLogos.entries.firstOrNull { it.key.equals(team, ignoreCase = true) }?.value.orEmpty(),
        Modifier.size(144.dp))
    Text(team, style = MaterialTheme.typography.headlineSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBack) { Text("Teams") }
        if (canEdit) Button(enabled = !busy, onClick = onAdd) { Text("Add player") }
    }
    if (canEdit) TextButton(enabled = !busy, onClick = { pendingDelete = true }) {
        Text("Delete team", color = MaterialTheme.colorScheme.error)
    }
    if (players.isEmpty()) Text("This team has no players yet.")
    players.forEach { player ->
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerAvatar(player.name, player.logoUri, Modifier.size(44.dp))
            Column(Modifier.weight(1f)) {
                Text(player.name, style = MaterialTheme.typography.titleMedium)
                if (player.role.isNotBlank()) Text(player.role, style = MaterialTheme.typography.bodySmall)
            }
            if (canEdit) TextButton(enabled = !busy, onClick = { pendingRemoval = player }) { Text("Remove") }
        }
    }
    pendingRemoval?.let { player ->
        AlertDialog(onDismissRequest = { pendingRemoval = null }, title = { Text("Remove player from team?") },
            text = { Text("${player.name} will remain in Players without a team. Existing match rosters will not change.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { onRemove(player); pendingRemoval = null }) { Text("Remove") }
            }, dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Cancel") } })
    }
    if (pendingDelete) AlertDialog(onDismissRequest = { pendingDelete = false }, title = { Text("Delete team?") },
        text = { Text("Players will remain registered without a team. Existing matches and tournament standings will not change.") },
        confirmButton = { TextButton(enabled = !busy, onClick = { pendingDelete = false; onDelete() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { pendingDelete = false }) { Text("Cancel") } })
}

@Composable
private fun TeamPlayerPicker(team: String, players: List<PlayerProfile>, busy: Boolean,
                             onBack: () -> Unit, onAssign: (PlayerProfile) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    var pending by remember { mutableStateOf<PlayerProfile?>(null) }
    val candidates = remember(players, team, search) {
        filterPlayers(players, search)
    }
    Text("Add player to $team", style = MaterialTheme.typography.headlineSmall)
    OutlinedButton(onClick = onBack) { Text("Back to team") }
    PlayerSearchField(search) { search = it }
    if (candidates.isEmpty()) Text("No players match your search.")
    candidates.forEach { player ->
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerAvatar(player.name, player.logoUri, Modifier.size(40.dp))
            Column(Modifier.weight(1f)) {
                Text(player.name)
                if (player.team.isNotBlank()) Text(player.team, style = MaterialTheme.typography.bodySmall)
            }
            val added = player.team.trim().equals(team, ignoreCase = true)
            Checkbox(checked = added, enabled = !busy && !added, onCheckedChange = {
                if (player.team.isBlank()) onAssign(player) else pending = player
            })
        }
    }
    pending?.let { player ->
        AlertDialog(onDismissRequest = { pending = null }, title = { Text("Move player?") },
            text = { Text("Move ${player.name} from ${player.team} to $team? Existing match rosters will not change.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { onAssign(player); pending = null }) { Text("Move") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PlayerScreen(players: List<PlayerProfile>, hasPlayers: Boolean, search: String, onSearch: (String) -> Unit,
                         onEdit: (Long) -> Unit, onOpen: (Long) -> Unit,
                         onDelete: (Long) -> Unit, busy: Boolean, canEdit: Boolean) {
    var pendingDelete by remember { mutableStateOf<PlayerProfile?>(null) }
    PlayerSearchField(search, onSearch)
    Text("Profiles are reusable; editing one does not change existing match rosters.")
    if (players.isEmpty()) Text(if (hasPlayers) "No players match your search." else "No players yet.")
    players.forEach { player ->
        HorizontalDivider()
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).clickable { onOpen(player.id) }, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlayerAvatar(player.name, player.logoUri, Modifier.size(52.dp))
                Column {
                    Text(player.name, fontWeight = FontWeight.Bold)
                    val detail = listOf(player.team, player.role).filter { it.isNotBlank() }.joinToString(" · ")
                    if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (canEdit) {
                IconButton(enabled = !busy, onClick = { onEdit(player.id) }) {
                    Icon(painterResource(R.drawable.ic_edit), contentDescription = "Edit ${player.name}")
                }
                IconButton(enabled = !busy, onClick = { pendingDelete = player }) {
                    Icon(painterResource(R.drawable.ic_delete), contentDescription = "Delete ${player.name}")
                }
            }
        }
    }
    pendingDelete?.let { player ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("Delete player?") },
            text = { Text("Delete ${player.name}? Existing match rosters will not change.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = { onDelete(player.id); pendingDelete = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } })
    }
}

@Composable
private fun PlayerSearchField(search: String, onSearch: (String) -> Unit) {
    OutlinedTextField(search, onSearch, label = { Text("Search players") },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        trailingIcon = if (search.isNotEmpty()) {
            { IconButton(onClick = { onSearch("") }) {
                Icon(painterResource(R.drawable.ic_clear), contentDescription = "Clear search")
            } }
        } else null)
}

@Composable
private fun PlayerEditor(player: PlayerProfile?, onBack: () -> Unit, onSave: (PlayerProfile, String?) -> Unit, busy: Boolean) {
    val id = player?.id ?: 0L
    var name by rememberSaveable(id) { mutableStateOf(player?.name.orEmpty()) }
    var role by rememberSaveable(id) { mutableStateOf(player?.role.orEmpty()) }
    var photoChange by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val logoUri = photoChange ?: player?.logoUri.orEmpty()
    var photoError by remember(id) { mutableStateOf<String?>(null) }
    var loadingPhoto by remember(id) { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
                // The picker can grant temporary access even when permanent access is unavailable.
            }
            loadingPhoto = true
            photoError = null
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { PlayerPhoto.decode(context, uri).recycle() }
                    photoChange = uri.toString()
                } catch (error: java.io.IOException) {
                    photoError = "Could not read the selected photo. Choose a different image."
                } catch (error: SecurityException) {
                    photoError = "Could not access the selected photo. Try selecting it again."
                } catch (error: IllegalStateException) {
                    photoError = error.message ?: "Could not open the selected photo."
                } finally {
                    loadingPhoto = false
                }
            }
        }
    }
    Text(if (id == 0L) "Add player" else "Edit player", style = MaterialTheme.typography.headlineSmall)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayerAvatar(name, logoUri, Modifier.size(80.dp))
        Column {
            OutlinedButton(enabled = !busy && !loadingPhoto, onClick = {
                logoPicker.launch(arrayOf("image/*"))
            }) { Text(if (loadingPhoto) "Opening photo..." else if (logoUri.isBlank()) "Add player photo" else "Change photo") }
            if (logoUri.isNotBlank()) TextButton(enabled = !busy && !loadingPhoto, onClick = {
                photoChange = ""
                photoError = null
            }) {
                Text("Remove photo")
            }
        }
    }
    photoError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    OutlinedTextField(name, { name = it }, label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
    if (player?.team?.isNotBlank() == true) Text("Team: ${player.team} (manage in Teams)")
    OutlinedTextField(role, { role = it }, label = { Text("Role (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onBack) { Text("Back") }
        Button(enabled = !busy && !loadingPhoto && name.isNotBlank(), onClick = {
            onSave(PlayerProfile(id, name, player?.team.orEmpty(), role, logoUri), photoChange)
        }) {
            Text(if (id == 0L) "Add player" else "Save player")
        }
    }
}

@Composable
internal fun PlayerAvatar(name: String, uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, uri) {
        value = if (uri.isBlank()) null else withContext(Dispatchers.IO) {
            try {
                val source = Uri.parse(uri)
                if (source.scheme == "content" || source.scheme == "file") PlayerPhoto.decode(context, source)
                else loadTeamLogo(context, uri)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
        }
    }
    if (bitmap != null) {
        Image(bitmap!!.asImageBitmap(), contentDescription = "$name photo",
            modifier = modifier.clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        val initials = name.trim().split(Regex("\\s+")).filter(String::isNotBlank)
            .take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
        Surface(modifier = modifier, shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer) {
            Box(contentAlignment = Alignment.Center) {
                Text(initials, style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchScreen(config: MatchConfig, balls: List<Delivery>, state: MatchState, pendingSync: Boolean,
                        busy: Boolean, canEdit: Boolean, tab: Int,
                        onRecord: (Delivery) -> Unit, onUndo: () -> Unit, onTournament: (String) -> Unit,
                        onEdit: (Delivery, Int, Extra, Dismissal, String) -> Unit,
                        onPlayer: (String, String) -> Unit,
                        tournamentChoices: List<String>?) {
    val timeline = remember(config, balls) { MatchTimeline.build(config, balls) }
    if (pendingSync) {
        Text("Saved on this device. Waiting to sync with Firestore.",
            color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.bodyMedium)
    }
    when (tab) {
        1 -> { FullScorecard(config, state, onPlayer); return }
        2 -> { MatchSquads(config); return }
        3 -> { MatchOvers(state, timeline); return }
    }
    val innings = state.current
    val index = state.innings.size - 1
    val fielders = if (index == 0) config.players2 else config.players1
    val batters = if (index == 0) config.players1 else config.players2
    var runs by remember(index) { mutableIntStateOf(0) }
    var extra by remember(index) { mutableStateOf(Extra.NONE) }
    var dismissal by remember(index) { mutableStateOf(Dismissal.NONE) }
    var dismissed by remember(index) { mutableStateOf("") }
    var bowler by remember(index) { mutableStateOf("") }
    var selectedStriker by rememberSaveable(index) { mutableStateOf("") }
    var selectedNonStriker by rememberSaveable(index) { mutableStateOf("") }
    var selectedPower by rememberSaveable(index) { mutableStateOf<Boolean?>(false) }
    LaunchedEffect(balls) {
        runs = 0; extra = Extra.NONE; dismissal = Dismissal.NONE; dismissed = ""
        selectedStriker = ""; selectedNonStriker = ""
        if (innings.currentBowler.isEmpty()) { bowler = ""; selectedPower = false }
    }
    val chosenBowler = innings.currentBowler.ifEmpty { bowler }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(config, balls) { editing = false }
    var tournamentName by rememberSaveable(config.tournament) { mutableStateOf(config.tournament) }
    if (canEdit && config.tournamentId.isEmpty()) {
        if (tournamentChoices == null) {
            OutlinedTextField(tournamentName, { tournamentName = it }, label = { Text("Tournament") },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
        } else {
            TeamSelector(tournamentName, { tournamentName = it }, "Tournament", tournamentChoices, !busy && !pendingSync)
        }
        OutlinedButton(enabled = !busy && tournamentName.trim().ifEmpty { "Unassigned" } != config.tournament,
            onClick = { onTournament(tournamentName) }) { Text("Save tournament") }
    } else Text("Tournament: ${config.tournament}")
    if (state.innings.size == 2 && state.result == null) {
        val target = state.innings[0].runs + 1
        val runsNeeded = (target - innings.runs).coerceAtLeast(0)
        val ballsRemaining = (config.overs * 6 - innings.legalBalls).coerceAtLeast(0)
        Text(
            "${innings.team} need $runsNeeded ${if (runsNeeded == 1) "run" else "runs"} " +
                "from $ballsRemaining ${if (ballsRemaining == 1) "ball" else "balls"} to win",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )
    }
    state.innings.forEachIndexed { i, score ->
        Text("${score.team}: ${score.runs}/${score.wickets} (${Cricket.overs(score.legalBalls)}/${config.overs})",
            style = MaterialTheme.typography.titleLarge)
        if (i == 1) Text("Target: ${state.innings[0].runs + 1}")
    }
    LiveScorecard(innings, if (index == 0) config.team2 else config.team1, onPlayer)
    val lastBall = balls.lastOrNull()
    if (lastBall != null) {
        val before = remember(config, balls) { Cricket.calculate(config, balls.dropLast(1)) }
        val scoreBefore = before.innings.getOrNull(lastBall.innings)?.runs ?: 0
        val scoreAfter = state.innings[lastBall.innings].runs
        val difference = scoreAfter - scoreBefore
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Last delivery", style = MaterialTheme.typography.titleSmall)
                val latest = timeline.filterIsInstance<TimelineItem.Ball>().firstOrNull()
                if (latest != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (latest.marker.highlight != BallHighlight.NORMAL) BallBadge(latest.marker)
                    Text("${latest.commentary.number}  ${latest.commentary.description}", modifier = Modifier.weight(1f))
                }
                Text("Team score change: ${if (difference > 0) "+" else ""}$difference",
                    style = MaterialTheme.typography.bodySmall)
                if (canEdit) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = !busy && !editing, onClick = { editing = true }) { Text("Edit delivery") }
                        OutlinedButton(enabled = !busy && !editing, onClick = onUndo) { Text("Remove delivery") }
                    }
                    Text("Edit runs, extras or wicket; remove deletes the entire delivery.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (editing && canEdit) {
            LastDeliveryEditor(config, before, lastBall, busy,
                onCancel = { editing = false },
                onSave = { runs, extra, dismissal, dismissed ->
                    val replacement = lastBall.copy(runs = runs, extra = extra, dismissal = dismissal,
                        dismissed = if (dismissal == Dismissal.NONE) "" else dismissed)
                    if (replacement == lastBall) editing = false
                    else onEdit(lastBall, runs, extra, dismissal, dismissed)
                })
        }
    }
    if (state.result != null) {
        Text(state.result, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
    } else if (canEdit) {
        val isPower = if (config.manualSelection) innings.powerOver ?: selectedPower else innings.legalBalls / 6 + 1 in config.powerOvers
        Text("Over ${innings.legalBalls / 6 + 1}${if (isPower == true) " · POWER: runs ×2, wicket −5" else ""}")
        if (config.manualSelection && innings.currentBowler.isEmpty()) {
            Text("Choose the over type before the first delivery")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = selectedPower == false, onClick = { selectedPower = false }, label = { Text("Normal") })
                FilterChip(selected = selectedPower == true, enabled = !innings.powerOverUsed,
                    onClick = { selectedPower = true }, label = { Text("Power ×2 / −5") })
            }
        }
        val available = batters.filter { name -> innings.batting.none { it.name == name && (it.appeared || it.dismissal.isNotEmpty()) } }
        if (config.manualSelection && innings.striker.isEmpty()) {
            Text("Select striker")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                available.filter { it != selectedNonStriker && it != innings.nonStriker }.forEach { player ->
                    FilterChip(selected = selectedStriker == player, onClick = { selectedStriker = player }, label = { Text(player) })
                }
            }
        }
        if (config.manualSelection && innings.nonStriker.isEmpty()) {
            Text("Select non-striker")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                available.filter { it != selectedStriker && it != innings.striker }.forEach { player ->
                    FilterChip(selected = selectedNonStriker == player, onClick = { selectedNonStriker = player }, label = { Text(player) })
                }
            }
        }
        val striker = innings.striker.ifEmpty { selectedStriker }
        val nonStriker = innings.nonStriker.ifEmpty { selectedNonStriker }
        Text("Striker: ${striker.ifEmpty { "select" }}  |  Non-striker: ${nonStriker.ifEmpty { "select" }}")
        Text("Bowler: ${chosenBowler.ifEmpty { "select below" }}", fontWeight = FontWeight.Bold)
        if (innings.currentBowler.isEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                fielders.filter { it != innings.previousBowler }.forEach { player ->
                    FilterChip(selected = bowler == player, onClick = { bowler = player }, label = { Text(player) })
                }
            }
        }
        Text("Delivery type")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Extra.entries.forEach { item ->
                FilterChip(selected = extra == item, onClick = { extra = item }, label = { Text(item.name.replace('_', ' ')) })
            }
        }
        Text(if (extra == Extra.WIDE) "Additional runs after the wide" else "Runs completed / hit")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (0..6).forEach { value -> FilterChip(selected = runs == value, onClick = { runs = value }, label = { Text("$value") }) }
        }
        Text("Dismissal")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dismissal.entries.forEach { item ->
                FilterChip(selected = dismissal == item, onClick = {
                    dismissal = item
                    dismissed = if (item == Dismissal.NONE) "" else striker
                }, label = { Text(item.name.replace('_', ' ')) })
            }
        }
        if (dismissal != Dismissal.NONE) {
            Text(if (dismissal.allowsNonStrikerSelection) "Batter out" else "Batter out (striker only)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (if (dismissal.allowsNonStrikerSelection) listOf(striker, nonStriker) else listOf(striker))
                    .filter { it.isNotEmpty() }.forEach { player ->
                    FilterChip(selected = dismissed == player, onClick = { dismissed = player }, label = { Text(player) })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && !editing, onClick = {
                onRecord(Delivery(index, runs, extra, dismissal, if (dismissal == Dismissal.NONE) "" else dismissed, chosenBowler,
                    if (config.manualSelection) striker else "", if (config.manualSelection) nonStriker else "",
                    if (config.manualSelection) innings.powerOver ?: selectedPower else null))
            }) { Text("Record delivery") }
            OutlinedButton(enabled = lastBall != null && !busy && !editing, onClick = onUndo) { Text("Undo") }
        }
    }
    HorizontalDivider()
    if (timeline.isNotEmpty()) {
        Text("Ball-by-ball", style = MaterialTheme.typography.titleLarge)
        timeline.groupBy { item -> when (item) {
            is TimelineItem.Ball -> item.innings
            is TimelineItem.Over -> item.summary.innings
        } }.forEach { (inningsIndex, items) ->
            Text("${state.innings[inningsIndex].team} innings", style = MaterialTheme.typography.titleMedium)
            items.forEach { item ->
                when (item) {
                    is TimelineItem.Ball -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(item.commentary.number, fontWeight = FontWeight.Bold, modifier = Modifier.width(48.dp))
                        if (item.marker.highlight != BallHighlight.NORMAL) BallBadge(item.marker)
                        Text(item.commentary.description, modifier = Modifier.weight(1f))
                    }
                    is TimelineItem.Over -> CompletedOver(item.summary)
                }
            }
        }
    }

    Text("Byes on no-balls, penalty runs, retirements, substitutions, and unusual dismissals are not supported.",
        style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun LiveScorecard(innings: InningsState, bowlingTeam: String, onPlayer: (String, String) -> Unit) {
    val batters = innings.batting.filter { it.name == innings.striker || it.name == innings.nonStriker }
    val bowlerName = innings.currentBowler.ifEmpty { innings.previousBowler }
    val bowler = innings.bowling.firstOrNull { it.name == bowlerName }
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("At the crease", style = MaterialTheme.typography.titleMedium)
            BattingHeader()
            if (batters.isEmpty()) Text("Batters not selected yet.", style = MaterialTheme.typography.bodySmall)
            batters.forEachIndexed { index, batter ->
                if (index > 0) HorizontalDivider()
                BattingRow(batter, batter.name == innings.striker) { onPlayer(batter.name, innings.team) }
            }
            HorizontalDivider()
            BowlingHeader()
            if (bowler == null) Text("Bowler not selected yet.", style = MaterialTheme.typography.bodySmall)
            else BowlingRow(bowler) { onPlayer(bowler.name, bowlingTeam) }
        }
    }
}

@Composable
private fun BattingHeader() {
    Row(Modifier.fillMaxWidth()) {
        Text("Batter", modifier = Modifier.weight(3f), style = MaterialTheme.typography.labelMedium)
        listOf("R", "B", "4s", "6s", "SR").forEach {
            Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun BattingRow(batter: Batting, striker: Boolean, onPlayer: () -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(batter.name + if (striker) " *" else "", modifier = Modifier.weight(3f).clickable(onClick = onPlayer),
            color = MaterialTheme.colorScheme.primary)
        val strikeRate = if (batter.balls == 0) "-" else String.format(java.util.Locale.getDefault(), "%.1f", batter.runs * 100.0 / batter.balls)
        listOf("${batter.runs}", "${batter.balls}", "${batter.fours}", "${batter.sixes}", strikeRate).forEach {
            Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun BowlingHeader() {
    Row(Modifier.fillMaxWidth()) {
        Text("Bowler", modifier = Modifier.weight(3f), style = MaterialTheme.typography.labelMedium)
        listOf("O", "R", "W", "ER").forEach {
            Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun BowlingRow(bowler: Bowling, onPlayer: () -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        Text(bowler.name, modifier = Modifier.weight(3f).clickable(onClick = onPlayer),
            color = MaterialTheme.colorScheme.primary)
        val economy = if (bowler.balls == 0) "-" else String.format(java.util.Locale.getDefault(), "%.1f", bowler.runs * 6.0 / bowler.balls)
        listOf(Cricket.overs(bowler.balls), "${bowler.runs}", "${bowler.wickets}", economy).forEach {
            Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun FullScorecard(config: MatchConfig, state: MatchState, onPlayer: (String, String) -> Unit) {
    state.innings.forEachIndexed { index, score ->
        var expanded by rememberSaveable(index, score.team) { mutableStateOf(true) }
        OutlinedCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth()
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(onClickLabel = if (expanded) "Collapse innings" else "Expand innings") {
                    expanded = !expanded
                }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${score.team} · ${score.runs}/${score.wickets} (${Cricket.overs(score.legalBalls)})",
                        style = MaterialTheme.typography.titleMedium)
                    val rr = score.runRate?.let { String.format(java.util.Locale.ROOT, "%.2f", it) } ?: "-"
                    Text("Innings ${index + 1} · RR $rr", style = MaterialTheme.typography.bodySmall)
                }
                Icon(painterResource(R.drawable.ic_expand_more), contentDescription = null,
                    modifier = Modifier.rotate(if (expanded) 180f else 0f),
                    tint = MaterialTheme.colorScheme.primary)
            }
            if (expanded) {
                HorizontalDivider()
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BattingHeader()
                    score.batting.filter { it.appeared || it.dismissal.isNotEmpty() }.forEach { batter ->
                        HorizontalDivider()
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            BattingRow(batter, batter.name == score.striker && !score.complete) {
                                onPlayer(batter.name, score.team)
                            }
                            Text(batter.dismissal.ifEmpty { "not out" }, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider()
                    Text("Extras ${score.extras}")
                    val yetToBat = score.batting.filterNot { it.appeared || it.dismissal.isNotEmpty() }
                    if (yetToBat.isNotEmpty()) {
                        Text("Yet to bat", style = MaterialTheme.typography.labelMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            yetToBat.forEach { batter ->
                                Text(batter.name, Modifier.clickable { onPlayer(batter.name, score.team) },
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    HorizontalDivider()
                    BowlingHeader()
                    score.bowling.filter { it.balls > 0 || it.runs > 0 || it.wickets > 0 }.forEach { bowler ->
                        HorizontalDivider()
                        BowlingRow(bowler) {
                            onPlayer(bowler.name, if (index == 0) config.team2 else config.team1)
                        }
                    }
                    HorizontalDivider()
                    if (score.powerOvers.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Power overs", style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold)
                                score.powerOvers.forEach { power ->
                                    HorizontalDivider(color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                                    Text("Over ${power.over}", style = MaterialTheme.typography.labelLarge)
                                    Text("Bowler: ${power.bowler}",
                                        modifier = Modifier.clickable {
                                            onPlayer(power.bowler, if (index == 0) config.team2 else config.team1)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                                    Text("Runs including extras: ${power.runs / 2} × 2 = ${power.runs}",
                                        style = MaterialTheme.typography.bodySmall)
                                    if (power.wickets > 0) {
                                        Text("Wicket deductions: ${power.wickets} × 5 = −${power.deductions}",
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text("Total added to score: ${power.netRuns}",
                                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        HorizontalDivider()
                    }
                    Text("Fall of wickets", style = MaterialTheme.typography.titleSmall)
                    if (score.fallOfWickets.isEmpty()) {
                        Text("No wickets fallen.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Row(Modifier.fillMaxWidth()) {
                            Text("Score", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                            Text("Batter", Modifier.weight(3f), style = MaterialTheme.typography.labelMedium)
                            Text("Overs", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                        }
                        score.fallOfWickets.forEach { wicket ->
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth()) {
                                Text("${wicket.runs}/${wicket.wicket}", Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall)
                                Text(wicket.batter, Modifier.weight(3f).clickable { onPlayer(wicket.batter, score.team) },
                                    color = MaterialTheme.colorScheme.primary)
                                Text(Cricket.overs(wicket.legalBalls), Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchSquads(config: MatchConfig) {
    Text("Playing squads", style = MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(config.team1 to config.players1, config.team2 to config.players2).forEach { (team, players) ->
            ElevatedCard(Modifier.weight(1f)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(team, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    HorizontalDivider()
                    players.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchOvers(state: MatchState, timeline: List<TimelineItem>) {
    var selected by rememberSaveable { mutableIntStateOf(state.innings.lastIndex) }
    val innings = selected.coerceIn(0, state.innings.lastIndex)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        state.innings.forEachIndexed { index, score ->
            FilterChip(selected = innings == index, onClick = { selected = index }, label = { Text(score.team) })
        }
    }
    val balls = timeline.filterIsInstance<TimelineItem.Ball>().filter { it.innings == innings }
    if (balls.isEmpty()) Text("No deliveries in this innings yet.")
    balls.groupBy { it.commentary.number.substringBefore('.').toInt() }.forEach { (over, entries) ->
        val chronological = entries.asReversed()
        val last = entries.first()
        ElevatedCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.width(64.dp)) {
                    Text("Over ${over + 1}", fontWeight = FontWeight.Bold)
                    Text("${last.score}/${last.wickets}", style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${chronological.first().bowler} to ${chronological.map { it.batter }.distinct().joinToString(" & ")}")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        chronological.forEach { ball -> BallBadge(ball.marker) }
                    }
                }
                Text("${entries.sumOf { it.change }}", fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompletedOver(over: OverSummary) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${over.team} · Over ${over.over}  |  ${over.runs}/${over.wickets}",
                style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                over.balls.forEach { BallBadge(it) }
            }
            Text("${over.overRuns} team runs${if (over.powerOver) " · power over" else ""}")
            HorizontalDivider()
            over.batters.forEach { Text("${it.name}  ${it.runs} (${it.balls})") }
            Text("${over.bowler.name}  ${over.bowler.wickets}-${over.bowler.runs} (${Cricket.overs(over.bowler.balls)})")
        }
    }
}

@Composable
private fun BallBadge(marker: BallMarker) {
    val (background, foreground) = when (marker.highlight) {
        BallHighlight.WIDE -> Color(0xFFFFDEA5) to Color(0xFF5D3B00)
        BallHighlight.NO_BALL -> Color(0xFFFFDAD6) to Color(0xFF740B08)
        BallHighlight.FOUR -> Color(0xFFCEE5FF) to Color(0xFF003460)
        BallHighlight.SIX -> Color(0xFFEADDFF) to Color(0xFF39145F)
        BallHighlight.WICKET -> Color(0xFF8C1D18) to Color.White
        BallHighlight.NORMAL -> MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurface
    }
    Surface(shape = RoundedCornerShape(6.dp), color = background, contentColor = foreground) {
        Text(if (marker.symbol == "0") "·" else marker.symbol,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelLarge)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LastDeliveryEditor(config: MatchConfig, before: MatchState, original: Delivery, busy: Boolean,
                                   onCancel: () -> Unit, onSave: (Int, Extra, Dismissal, String) -> Unit) {
        var runs by rememberSaveable { mutableIntStateOf(original.runs) }
        var extra by rememberSaveable { mutableStateOf(original.extra) }
        var dismissal by rememberSaveable { mutableStateOf(original.dismissal) }
        var dismissed by rememberSaveable { mutableStateOf(original.dismissed) }
        var error by rememberSaveable { mutableStateOf<String?>(null) }
        val previous = before.current
        val striker = previous.striker.ifEmpty { original.striker }
        val nonStriker = previous.nonStriker.ifEmpty { original.nonStriker }
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Edit last delivery", style = MaterialTheme.typography.titleMedium)
                Text("Bowler: ${original.bowler} · Striker: $striker · Non-striker: $nonStriker")
                Text("The bowler, batters and power-over choice are unchanged.")
                Text("Delivery type")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Extra.entries.forEach { item ->
                        FilterChip(selected = extra == item, enabled = !busy, onClick = { extra = item; error = null },
                            label = { Text(item.name.replace('_', ' ')) })
                    }
                }
                Text(if (extra == Extra.WIDE) "Additional runs after the wide" else "Runs completed / hit")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (0..6).forEach { value ->
                        FilterChip(selected = runs == value, enabled = !busy, onClick = { runs = value; error = null },
                            label = { Text("$value") })
                    }
                }
                Text("Dismissal")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dismissal.entries.forEach { item ->
                        FilterChip(selected = dismissal == item, enabled = !busy, onClick = {
                            dismissal = item
                            dismissed = if (item == Dismissal.NONE) "" else striker
                            error = null
                        },
                            label = { Text(item.name.replace('_', ' ')) })
                    }
                }
                if (dismissal != Dismissal.NONE) {
                    Text(if (dismissal.allowsNonStrikerSelection) "Batter out" else "Batter out (striker only)")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        (if (dismissal.allowsNonStrikerSelection) listOf(striker, nonStriker) else listOf(striker))
                            .filter { it.isNotEmpty() }.forEach { player ->
                            FilterChip(selected = dismissed == player, enabled = !busy,
                                onClick = { dismissed = player; error = null }, label = { Text(player) })
                        }
                    }
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !busy, onClick = {
                        val replacement = original.copy(runs = runs, extra = extra, dismissal = dismissal,
                            dismissed = if (dismissal == Dismissal.NONE) "" else dismissed)
                        error = Cricket.validate(config, before, replacement)
                        if (error == null) onSave(runs, extra, dismissal, dismissed)
                    }) { Text("Save correction") }
                    OutlinedButton(enabled = !busy, onClick = onCancel) { Text("Cancel") }
                }
            }
        }
    }
