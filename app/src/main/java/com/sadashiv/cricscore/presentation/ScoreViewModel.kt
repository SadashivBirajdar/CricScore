package com.sadashiv.cricscore.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.sadashiv.cricscore.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

enum class Screen { HOME, MATCHES, STATS, RANKING, STANDINGS, SETUP, PLAYERS, PLAYER_EDITOR, TEAMS, TEAM_CREATE, TEAM_DETAIL, TEAM_ADD_PLAYER, MATCH, ACCOUNT, ADMIN }

data class MatchPresentation(val match: SavedMatch, val score: MatchState)

internal fun filterPlayers(players: List<PlayerProfile>, search: String): List<PlayerProfile> {
    val query = search.trim()
    return if (query.isEmpty()) players else players.filter { it.name.contains(query, ignoreCase = true) }
}

internal fun registeredTeams(players: List<PlayerProfile>): List<String> =
    players.map { it.team.trim() }.filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }.sortedWith(String.CASE_INSENSITIVE_ORDER)

data class ScoreUiState(
    val screen: Screen = Screen.HOME,
    val selectedId: Long = 0,
    val matches: List<MatchPresentation> = emptyList(),
    val players: List<PlayerProfile> = emptyList(),
    val savedTeams: List<String> = emptyList(),
    val teamLogos: Map<String, String> = emptyMap(),
    val teamLogoError: String? = null,
    val playerSearch: String = "",
    val tournaments: List<TournamentStats> = emptyList(),
    val standings: List<TournamentStandings> = emptyList(),
    val selectedTournament: String? = null,
    val busy: Boolean = false,
    val editingPlayerId: Long = 0,
    val selectedTeam: String = "",
    val loading: Boolean = true,
    val loadError: String? = null,
    val cloudEnabled: Boolean = false,
    val demoEnabled: Boolean = false,
    val email: String? = null,
    val approved: Boolean = false,
    val admin: Boolean = false,
    val requestPending: Boolean = false,
    val scorerRequests: List<ScorerAccount> = emptyList(),
    val approvedScorers: List<ScorerAccount> = emptyList(),
    val adminError: String? = null,
    val accountBusy: Boolean = false,
    val accessMessage: String? = null,
    val fromCache: Boolean? = null
) {
    val selected: MatchPresentation? get() = matches.firstOrNull { it.match.id == selectedId }
    val tournament: TournamentStats? get() = tournaments.firstOrNull { it.tournament == selectedTournament }
    val standing: TournamentStandings? get() = standings.firstOrNull { it.tournament == selectedTournament }
    val filteredPlayers: List<PlayerProfile> get() = filterPlayers(players, playerSearch)
    val teams: List<String> get() = (savedTeams + registeredTeams(players))
        .distinctBy { it.trim().lowercase(java.util.Locale.ROOT) }.sortedWith(String.CASE_INSENSITIVE_ORDER)
    val teamPlayers: List<PlayerProfile> get() =
        players.filter { it.team.trim().equals(selectedTeam, ignoreCase = true) }
}

class ScoreViewModel(
    private val repository: ScoreRepository,
    private val local: ScoreRepository = repository,
    private val demo: DemoLogin? = null
) : ViewModel() {
    private val cloud = repository as? OnlineScoreRepository
    private val mutableState = MutableStateFlow(ScoreUiState(cloudEnabled = cloud != null, demoEnabled = demo != null))
    val state: StateFlow<ScoreUiState> = mutableState.asStateFlow()
    private val messages = Channel<String>(Channel.BUFFERED)
    val events = messages.receiveAsFlow()

    init {
        require(demo == null || cloud == null) { "Demo login cannot be used with an online repository." }
        demo?.let { login ->
            viewModelScope.launch {
                login.access.collect { access ->
                    mutableState.update { it.copy(email = access.email, approved = access.approved, admin = access.admin) }
                }
            }
        }
        cloud?.let { online ->
            viewModelScope.launch {
                online.access().collectLatest { access ->
                    mutableState.update { it.copy(email = access.email, approved = access.approved,
                        admin = access.admin, requestPending = access.requestPending, accessMessage = access.message,
                        scorerRequests = emptyList(), approvedScorers = emptyList(), adminError = null) }
                    if (access.approved) online.schedulePendingMatchSync()
                    if (access.admin) coroutineScope {
                        launch {
                            online.scorerRequests()
                                .catch { error -> mutableState.update { it.copy(scorerRequests = emptyList(), adminError = "Could not load requests: ${error.message}") } }
                                .collect { requests -> mutableState.update { it.copy(scorerRequests = requests) } }
                        }
                        launch {
                            online.approvedScorers()
                                .catch { error -> mutableState.update { it.copy(approvedScorers = emptyList(), adminError = "Could not load scorers: ${error.message}") } }
                                .collect { scorers -> mutableState.update { it.copy(approvedScorers = scorers) } }
                        }
                    }
                }
            }
            viewModelScope.launch {
                online.showingCache.collect { cached -> mutableState.update { it.copy(fromCache = cached) } }
            }
        }
        viewModelScope.launch {
            repository.matches()
                .map { matches ->
                    Triple(matches.map { MatchPresentation(it, Cricket.calculate(it.config, it.deliveries)) },
                        TournamentStatistics.calculate(matches), TournamentTable.calculate(matches))
                }
                .catch { error -> mutableState.update { it.copy(loading = false, loadError = "Could not load matches: ${error.message}") } }
                .collect { (cards, tournaments, standings) ->
                    mutableState.update { state ->
                        state.copy(matches = cards, tournaments = tournaments, standings = standings, loading = false,
                            selectedTournament = tournaments.firstOrNull {
                                it.tournament.equals(state.selectedTournament, ignoreCase = true)
                            }?.tournament ?: tournaments.firstOrNull()?.tournament)
                    }
                }
        }
        viewModelScope.launch {
            repository.players()
                .catch { error -> mutableState.update { it.copy(loadError = "Could not load players: ${error.message}") } }
                .collect { players -> mutableState.update { it.copy(players = players) } }
        }
        viewModelScope.launch {
            repository.teams()
                .catch { error -> mutableState.update { it.copy(loadError = "Could not load teams: ${error.message}") } }
                .collect { teams -> mutableState.update { it.copy(savedTeams = teams) } }
        }
        viewModelScope.launch {
            repository.teamLogos()
                .catch { error -> mutableState.update { it.copy(teamLogoError = "Could not load team logos: ${error.message}") } }
                .collect { logos -> mutableState.update { it.copy(teamLogos = logos, teamLogoError = null) } }
        }
    }

    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.isBlank()) return message("Enter email and password.")
        val online = cloud
        val login = demo
        if (online == null && login == null) return message("Firebase is not configured.")
        accountAction("Sign-in failed") {
            if (online != null) online.signIn(email, password) else checkNotNull(login).signIn(email, password)
        }
    }

    fun signOut() {
        cloud?.signOut()
        demo?.signOut()
    }

    fun register(email: String, password: String) {
        val online = cloud ?: return message("Firebase is not configured.")
        if (email.isBlank() || password.isBlank()) return message("Enter email and password.")
        accountAction("Registration failed") {
            online.register(email, password)
            message("Account created. Check your email for a verification link.")
        }
    }

    fun resendVerification() {
        val online = cloud ?: return
        accountAction("Could not send verification email") {
            online.resendVerification()
            message("Verification email sent.")
        }
    }

    fun resetPassword(email: String) {
        val online = cloud ?: return
        if (email.isBlank()) return message("Enter your email address.")
        accountAction("Could not send password reset") {
            online.resetPassword(email)
            message("If the account exists, check your email for a password reset link.")
        }
    }

    fun requestScorer() {
        val online = cloud ?: return
        if (state.value.email == null) return message("Sign in first.")
        accountAction("Could not request scorer access") {
            online.requestScorerAccess()
            message("Scorer request submitted for admin approval.")
        }
    }

    fun approveScorer(uid: String) = adminAction { it.approveScorer(uid) }
    fun rejectScorer(uid: String) = adminAction { it.rejectScorer(uid) }
    fun revokeScorer(uid: String) = adminAction { it.revokeScorer(uid) }

    private fun adminAction(action: suspend (OnlineScoreRepository) -> Unit) {
        val online = cloud ?: return
        if (!state.value.admin) return message("Admin access is required.")
        accountAction("Could not update scorer access") { action(online) }
    }

    private fun accountAction(label: String, action: suspend () -> Unit) {
        if (state.value.accountBusy) return
        mutableState.update { it.copy(accountBusy = true) }
        viewModelScope.launch {
            try { action() }
            catch (error: Exception) {
                if (error is CancellationException) throw error
                message("$label: ${error.localizedMessage ?: "unknown error"}")
            } finally { mutableState.update { it.copy(accountBusy = false) } }
        }
    }

    fun importLocal() {
        val online = cloud ?: return message("Firebase is not configured.")
        save {
            val count = online.importLocal(local)
            message("Imported $count local items. Previously imported items are unchanged.")
        }
    }

    fun navigate(screen: Screen) {
        mutableState.update { it.copy(screen = screen) }
    }

    fun openMatch(id: Long) {
        mutableState.update { it.copy(selectedId = id, screen = Screen.MATCH) }
    }

    fun openPlayerEditor(id: Long = 0) {
        mutableState.update { it.copy(editingPlayerId = id, screen = Screen.PLAYER_EDITOR) }
    }

    fun openTeam(team: String) {
        mutableState.update { it.copy(selectedTeam = team.trim(), screen = Screen.TEAM_DETAIL) }
    }

    fun saveTeamLogo(team: String, uri: String) {
        val name = state.value.teams.firstOrNull { it.equals(team.trim(), ignoreCase = true) }
            ?: return message("Team no longer exists.")
        save { repository.saveTeamLogo(name, uri) }
    }

    fun reportError(message: String) {
        this.message(message)
    }

    fun createTeam(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.length > 200) return message("Enter a team name of up to 200 characters.")
        if (state.value.teams.any { it.equals(trimmed, ignoreCase = true) }) return message("This team already exists.")
        save {
            check(repository.createTeam(trimmed)) { "This team already exists." }
            mutableState.first { state -> state.savedTeams.any { it.equals(trimmed, true) } || state.loadError != null }
            if (state.value.loadError == null && state.value.screen == Screen.TEAM_CREATE) openTeam(trimmed)
        }
    }

    fun renameTeam(oldName: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed.length > 200) return message("Enter a team name of up to 200 characters.")
        if (state.value.teams.none { it == oldName }) return message("Team no longer exists.")
        if (state.value.teams.any { it != oldName && it.equals(trimmed, true) }) return message("This team already exists.")
        if (oldName == trimmed) return
        save {
            repository.renameTeam(oldName, trimmed)
            mutableState.first { state ->
                (state.savedTeams.any { it == trimmed } &&
                    (oldName.equals(trimmed, true) || state.players.none { it.team.trim().equals(oldName, true) })) ||
                    state.loadError != null
            }
            mutableState.update {
                if (it.selectedTeam == oldName) it.copy(selectedTeam = trimmed) else it
            }
        }
    }

    fun assignPlayerToTeam(id: Long, team: String, expectedTeam: String) {
        val player = state.value.players.firstOrNull { it.id == id } ?: return message("Player is no longer available.")
        if (!player.team.trim().equals(expectedTeam.trim(), ignoreCase = true))
            return message("The player's team changed. Review the latest team before moving them.")
        val target = state.value.teams.firstOrNull { it.equals(team.trim(), ignoreCase = true) }
            ?: return message("Team is no longer available.")
        if (player.team.trim().equals(target, ignoreCase = true)) return message("Player is already on this team.")
        save {
            repository.updatePlayerTeam(player.id, player.team, target)
            mutableState.first { state -> state.players.any { it.id == player.id && it.team == target } || state.loadError != null }
        }
    }

    fun removePlayerFromTeam(id: Long, expectedTeam: String) {
        val player = state.value.players.firstOrNull { it.id == id } ?: return message("Player is no longer available.")
        if (expectedTeam.isBlank() || !player.team.trim().equals(expectedTeam.trim(), ignoreCase = true))
            return message("The player's team changed. Review the latest team before removing them.")
        save {
            repository.updatePlayerTeam(id, player.team, "")
            mutableState.first { state ->
                state.players.any { it.id == id && it.team.isEmpty() } || state.loadError != null
            }
        }
    }

    fun deleteTeam(team: String) {
        val name = state.value.teams.firstOrNull { it.equals(team.trim(), ignoreCase = true) }
            ?: return message("Team no longer exists.")
        save {
            repository.deleteTeam(name)
            mutableState.first { state ->
                (state.savedTeams.none { it.equals(name, true) } &&
                    state.players.none { it.team.trim().equals(name, true) }) || state.loadError != null
            }
            mutableState.update {
                if (it.loadError == null && it.screen == Screen.TEAM_DETAIL && it.selectedTeam.equals(name, true))
                    it.copy(screen = Screen.TEAMS, selectedTeam = "") else it
            }
        }
    }

    fun searchPlayers(query: String) {
        mutableState.update { it.copy(playerSearch = query) }
    }

    fun selectTournament(tournament: String) {
        mutableState.update { it.copy(selectedTournament = tournament) }
    }

    fun assignTournament(name: String) {
        val match = state.value.selected?.match ?: return message("Match is not available.")
        val tournament = name.trim().ifEmpty { "Unassigned" }
        if (tournament != match.config.tournament) updateMatch(match, MatchChange.SetTournament(tournament))
    }

    fun createMatch(setup: MatchSetup) {
        val result = setup.validate()
        val config = result.getOrElse { return message(it.message ?: "Invalid match setup.") }
        save {
            val match = SavedMatch(title = "${config.team1} vs ${config.team2}", config = config)
            val id = repository.saveMatch(match)
            mutableState.first { state -> state.matches.any { it.match.id == id } || state.loadError != null }
            if (state.value.matches.firstOrNull { it.match.id == id }?.match?.pendingSync == true) {
                message("Match saved on this device. It will sync to Firestore when writes are available.")
            }
            if (state.value.loadError == null && state.value.screen == Screen.SETUP) openMatch(id)
        }
    }

    fun createTeamMatch(team1: String, team2: String, count: String, selected1: List<Long>, selected2: List<Long>,
                        overs: String, tournament: String, team2First: Boolean) {
        val snapshot = state.value
        val first = snapshot.teams.firstOrNull { it == team1 } ?: return message("Select the first team.")
        val second = snapshot.teams.firstOrNull { it == team2 } ?: return message("Select the second team.")
        if (first.equals(second, true)) return message("Select two different teams.")
        val size = count.toIntOrNull()
        if (size == null || size !in 2..11) return message("Enter 2 to 11 players per team.")
        fun roster(team: String, selected: List<Long>): List<PlayerProfile>? {
            val available = snapshot.players.filter { it.team.trim().equals(team, true) }
            if (available.size < size) return null
            if (available.size == size) return available
            val chosen = available.filter { it.id in selected }
            return chosen.takeIf { it.size == size }
        }
        val roster1 = roster(first, selected1) ?: return message("$first needs $size playing members. Update the team or select players.")
        val roster2 = roster(second, selected2) ?: return message("$second needs $size playing members. Update the team or select players.")
        createMatch(MatchSetup(first, second, roster1.joinToString("\n") { it.name },
            roster2.joinToString("\n") { it.name }, overs, "", tournament, team2BatsFirst = team2First, manualSelection = true))
    }

    fun savePlayer(player: PlayerProfile) = savePlayer(player, returnToPlayers = false)

    fun savePlayerFromEditor(player: PlayerProfile) = savePlayer(player, returnToPlayers = true)

    private fun savePlayer(player: PlayerProfile, returnToPlayers: Boolean) {
        if (player.name.isBlank()) return message("Enter a player name.")
        save {
            val name = player.name.trim()
            val role = player.role.trim()
            val id = if (returnToPlayers && player.id != 0L) {
                repository.updatePlayerDetails(player.id, name, role, player.logoUri)
                player.id
            } else repository.savePlayer(player.copy(name = name, team = if (returnToPlayers) "" else player.team.trim(), role = role))
            mutableState.first { state -> state.players.any { it.id == id && it.name == name && it.role == role } || state.loadError != null }
            if (state.value.loadError != null) return@save
            mutableState.update {
                it.copy(screen = if (returnToPlayers && it.screen == Screen.PLAYER_EDITOR &&
                        it.editingPlayerId == player.id) Screen.PLAYERS else it.screen)
            }
        }
    }
    fun deletePlayer(id: Long) = save { repository.deletePlayer(id) }

    fun recordDelivery(ball: Delivery) {
        val selected = state.value.selected ?: return message("Match is not available.")
        val error = Cricket.validate(selected.match.config, selected.score, ball)
        if (error != null) return message(error)
        updateMatch(selected.match, MatchChange.RecordDelivery(selected.match, ball))
    }

    fun undo() {
        val match = state.value.selected?.match ?: return message("Match is not available.")
        if (match.deliveries.isNotEmpty()) updateMatch(match, MatchChange.Undo(match))
    }

    fun editLastDelivery(expected: Delivery, runs: Int, extra: Extra, dismissal: Dismissal, dismissed: String) {
        val match = state.value.selected?.match ?: return message("Match is not available.")
        if (match.deliveries.lastOrNull() != expected) return message("The last delivery changed. Open the editor again.")
        val replacement = expected.copy(runs = runs, extra = extra, dismissal = dismissal,
            dismissed = if (dismissal == Dismissal.NONE) "" else dismissed)
        if (replacement == expected) return
        val previous = match.deliveries.dropLast(1)
        val error = Cricket.validate(match.config, Cricket.calculate(match.config, previous), replacement)
        if (error != null) return message(error)
        updateMatch(match, MatchChange.EditLast(match, expected, replacement))
    }

    private fun updateMatch(base: SavedMatch, change: MatchChange) = save {
        val match = repository.updateMatch(base.id, change)
        if (match.pendingSync) {
            message("Saved on this device. It will sync to Firestore when writes are available.")
            return@save
        }
        val updated = mutableState.first { state ->
            state.matches.any {
                it.match.id == match.id && if (cloud != null) it.match.revision >= match.revision else it.match == match
            } || state.loadError != null
        }
        val actual = updated.matches.firstOrNull { it.match.id == match.id }?.match
        if (actual != null && (actual.config != match.config || actual.deliveries != match.deliveries)) {
            message("The match was updated again on another device; showing the latest score.")
        }
    }

    fun message(text: String) {
        messages.trySend(text)
    }

    private fun save(action: suspend () -> Unit) {
        if (state.value.busy || state.value.loadError != null) return
        if (cloud == null && demo == null) return message("Firebase must be configured and scorer access approved to make changes.")
        if (!state.value.approved) return message("Sign in with an approved scorer account to make changes.")
        mutableState.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                action()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                message("Could not save: ${error.localizedMessage ?: "storage error"}")
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    class Factory(
        private val repository: ScoreRepository,
        private val local: ScoreRepository = repository,
        private val demo: DemoLogin? = null
    ) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(ScoreViewModel::class.java))
            @Suppress("UNCHECKED_CAST")
            return ScoreViewModel(repository, local, demo) as T
        }
    }
}
