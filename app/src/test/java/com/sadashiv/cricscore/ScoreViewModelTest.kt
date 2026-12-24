package com.sadashiv.cricscore

import com.sadashiv.cricscore.domain.*
import com.sadashiv.cricscore.presentation.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ScoreViewModelTest {
    private val setup = MatchSetup(" A ", " B ", "A1\nA2\nA3", "B1\nB2\nB3", "2", "1")

    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun createRecordUndoAndReopenPreserveScoringState() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        assertEquals(Screen.MATCH, vm.state.value.screen)
        assertEquals("A", vm.state.value.selected!!.match.config.team1)
        vm.recordDelivery(Delivery(0, 4, Extra.NONE, Dismissal.NONE, "", "B1"))
        advanceUntilIdle()
        assertEquals(8, vm.state.value.selected!!.score.current.runs)
        vm.navigate(Screen.HOME)
        vm.openMatch(1)
        assertEquals(8, vm.state.value.selected!!.score.current.runs)
        vm.undo()
        advanceUntilIdle()
        assertEquals(0, vm.state.value.selected!!.score.current.runs)
        assertTrue(repo.matchData.value.single().deliveries.isEmpty())
    }

    @Test fun invalidDeliveryAndFailedWriteDoNotChangeScore() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", ""))
        assertEquals("Select a bowler.", vm.events.first())
        repo.failWrites = true
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1"))
        advanceUntilIdle()
        assertEquals("Could not save: disk error", vm.events.first())
        assertFalse(vm.state.value.busy)
        assertEquals(0, vm.state.value.selected!!.score.current.runs)
    }

    @Test fun profileSaveAndInvalidSetupAreHandledByViewModel() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.createMatch(setup.copy(powerOvers = "3"))
        assertEquals("Power overs must be comma-separated numbers within the innings.", vm.events.first())
        assertTrue(repo.matchData.value.isEmpty())
        vm.savePlayer(PlayerProfile(name = " Alice ", team = " A ", role = " Batter "))
        advanceUntilIdle()
        assertEquals("Alice", vm.state.value.players.single().name)
    }

    @Test fun playerEditorReturnsToListOnlyAfterSuccessfulSave() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.openPlayerEditor()
        assertEquals(Screen.PLAYER_EDITOR, vm.state.value.screen)
        repo.failWrites = true
        vm.savePlayerFromEditor(PlayerProfile(name = "Alice", team = "", role = ""))
        advanceUntilIdle()
        assertEquals("Could not save: disk error", vm.events.first())
        assertEquals(Screen.PLAYER_EDITOR, vm.state.value.screen)
        repo.failWrites = false
        vm.savePlayerFromEditor(PlayerProfile(name = "Alice", team = "", role = ""))
        advanceUntilIdle()
        assertEquals(Screen.PLAYERS, vm.state.value.screen)
        assertEquals("Alice", vm.state.value.players.single().name)
        vm.openPlayerEditor(1)
        assertEquals(1L, vm.state.value.editingPlayerId)
        vm.savePlayerFromEditor(PlayerProfile(id = 1, name = "Alice Updated", team = "", role = ""))
        advanceUntilIdle()
        assertEquals(Screen.PLAYERS, vm.state.value.screen)
        assertEquals("Alice Updated", vm.state.value.players.single().name)
    }

    @Test fun playerSearchFiltersNamesAndTracksProfileChanges() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val alice = PlayerProfile(1, "Alice Smith", "A", "")
        val bob = PlayerProfile(2, "Bob", "B", "")
        repo.playerData.value = listOf(alice, bob)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        assertEquals(listOf(alice, bob), vm.state.value.filteredPlayers)
        vm.searchPlayers("  sMi  ")
        assertEquals(listOf(alice), vm.state.value.filteredPlayers)
        vm.openPlayerEditor(alice.id)
        vm.navigate(Screen.PLAYERS)
        assertEquals(listOf(alice), vm.state.value.filteredPlayers)
        repo.playerData.value = listOf(bob)
        advanceUntilIdle()
        assertTrue(vm.state.value.filteredPlayers.isEmpty())
        vm.searchPlayers("")
        assertEquals(listOf(bob), vm.state.value.filteredPlayers)
        vm.searchPlayers("  ")
        assertEquals(listOf(bob), vm.state.value.filteredPlayers)
    }

    @Test fun playerEditorSaveDoesNotOverrideLaterNavigation() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val vm = ScoreViewModel(FakeRepository())
        advanceUntilIdle()
        vm.openPlayerEditor()
        vm.savePlayerFromEditor(PlayerProfile(name = "Alice", team = "", role = ""))
        vm.navigate(Screen.MATCHES)
        advanceUntilIdle()
        assertEquals(Screen.MATCHES, vm.state.value.screen)
    }

    @Test fun teamsAreGroupedAndRegisteredPlayerCanBeMoved() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val alice = PlayerProfile(1, "Alice", " Lions ", "Captain")
        val bob = PlayerProfile(2, "Bob", "lions", "")
        val charlie = PlayerProfile(3, "Charlie", "Tigers", "Bowler")
        repo.playerData.value = listOf(alice, bob, charlie)
        repo.teamData.value = listOf("Lions", "Tigers")
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        assertEquals(listOf("Lions", "Tigers"), vm.state.value.teams)
        vm.openTeam("Lions")
        assertEquals(setOf(alice, bob), vm.state.value.teamPlayers.toSet())
        vm.navigate(Screen.TEAM_ADD_PLAYER)
        vm.assignPlayerToTeam(3, "Lions", "Tigers")
        advanceUntilIdle()
        assertEquals(Screen.TEAM_ADD_PLAYER, vm.state.value.screen)
        assertEquals(charlie.copy(team = "Lions"), repo.playerData.value.first { it.id == 3L })
        assertEquals(3, vm.state.value.teamPlayers.size)
        assertEquals(listOf("Lions", "Tigers"), vm.state.value.teams)
    }

    @Test fun teamMoveRejectsStaleConfirmationAndFailedWrites() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        repo.playerData.value = listOf(PlayerProfile(1, "Alice", "Lions", ""), PlayerProfile(2, "Bob", "Tigers", ""))
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.openTeam("Lions")
        vm.navigate(Screen.TEAM_ADD_PLAYER)
        vm.assignPlayerToTeam(2, "Lions", "Other")
        assertEquals("The player's team changed. Review the latest team before moving them.", vm.events.first())
        repo.failWrites = true
        vm.assignPlayerToTeam(2, "Lions", "Tigers")
        advanceUntilIdle()
        assertEquals("Could not save: disk error", vm.events.first())
        assertEquals("Tigers", repo.playerData.value.first { it.id == 2L }.team)
        assertEquals(Screen.TEAM_ADD_PLAYER, vm.state.value.screen)
    }

    @Test fun teamRemovalKeepsPlayerAndPreservesOtherProfileFields() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val player = PlayerProfile(1, "Alice", "Lions", "Captain")
        repo.playerData.value = listOf(player, PlayerProfile(2, "Bob", "Lions", ""))
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.openTeam("Lions")
        vm.removePlayerFromTeam(1, "Lions")
        advanceUntilIdle()
        assertEquals(player.copy(team = ""), repo.playerData.value.first { it.id == 1L })
        assertEquals(listOf("Bob"), vm.state.value.teamPlayers.map { it.name })
        vm.removePlayerFromTeam(1, "Lions")
        assertEquals("The player's team changed. Review the latest team before removing them.", vm.events.first())
    }

    @Test fun emptyTeamIsCreatedAndVisibleWithoutPlayers() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.TEAM_CREATE)
        vm.createTeam(" Lions ")
        advanceUntilIdle()
        assertEquals(Screen.TEAM_DETAIL, vm.state.value.screen)
        assertEquals(listOf("Lions"), vm.state.value.teams)
        assertTrue(vm.state.value.teamPlayers.isEmpty())
        vm.createTeam("lions")
        assertEquals("This team already exists.", vm.events.first())
    }

    @Test fun deletingTeamKeepsProfilesAndMatches() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val config = MatchConfig("Lions", "Tigers", listOf("Alice", "A2"), listOf("B1", "B2"), 1, emptySet())
        val match = SavedMatch(id = 1, title = "Lions vs Tigers", config = config)
        repo.matchData.value = listOf(match)
        repo.teamData.value = listOf("Lions", "Tigers")
        repo.playerData.value = listOf(PlayerProfile(1, "Alice", "Lions", "Captain"), PlayerProfile(2, "B1", "Tigers", ""))
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.openTeam("Lions")
        vm.deleteTeam("Lions")
        advanceUntilIdle()
        assertEquals(Screen.TEAMS, vm.state.value.screen)
        assertEquals(PlayerProfile(1, "Alice", "", "Captain"), repo.playerData.value.first())
        assertEquals(listOf("Tigers"), vm.state.value.teams)
        assertEquals(match, repo.matchData.value.single())
    }

    @Test fun renamingTeamUpdatesPlayersButNotPastMatches() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val match = SavedMatch(id = 1, title = "Lions vs Tigers",
            config = MatchConfig("Lions", "Tigers", listOf("Alice", "A2"), listOf("B1", "B2"), 1, emptySet()))
        repo.matchData.value = listOf(match)
        repo.teamData.value = listOf("Lions", "Tigers")
        repo.playerData.value = listOf(PlayerProfile(1, "Alice", "Lions", "Captain"))
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.renameTeam("Lions", "TIGERS")
        assertEquals("This team already exists.", vm.events.first())
        vm.renameTeam("Lions", " Panthers ")
        advanceUntilIdle()
        assertEquals(listOf("Panthers", "Tigers"), vm.state.value.teams)
        assertEquals("Panthers", repo.playerData.value.single().team)
        assertEquals(match, repo.matchData.value.single())
        vm.renameTeam("Panthers", "PANTHERS")
        advanceUntilIdle()
        assertEquals("PANTHERS", repo.playerData.value.single().team)
    }

    @Test fun teamMatchRequiresCorrectSizeAndUsesChosenPlayers() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        repo.teamData.value = listOf("A", "B")
        repo.playerData.value = listOf(
            PlayerProfile(1, "A1", "A", ""), PlayerProfile(2, "A2", "A", ""),
            PlayerProfile(3, "A3", "A", ""), PlayerProfile(4, "B1", "B", ""),
            PlayerProfile(5, "B2", "B", ""))
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createTeamMatch("A", "B", "2", listOf(1), emptyList(), "2", "Cup", false)
        assertEquals("A needs 2 playing members. Update the team or select players.", vm.events.first())
        vm.createTeamMatch("A", "B", "3", emptyList(), emptyList(), "2", "Cup", false)
        assertEquals("B needs 3 playing members. Update the team or select players.", vm.events.first())
        vm.createTeamMatch("A", "B", "2", listOf(1, 3), emptyList(), "2", "Cup", false)
        advanceUntilIdle()
        assertEquals(listOf("A1", "A3"), repo.matchData.value.single().config.players1)
        assertEquals(listOf("B1", "B2"), repo.matchData.value.single().config.players2)
    }

    @Test fun resettingDefaultsRequiresAdminWithoutRequiringScorerApproval() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.restoreDefaultTeams()
        assertEquals("Admin access is required.", vm.events.first())
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        advanceUntilIdle()
        vm.restoreDefaultTeams()
        assertEquals("Admin access is required.", vm.events.first())
        assertTrue(repo.actions.isEmpty())

        repo.accessData.value = CloudAccess("admin@example.com", admin = true)
        advanceUntilIdle()
        vm.restoreDefaultTeams()
        advanceUntilIdle()
        assertEquals(listOf("restore-defaults"), repo.actions)
        assertEquals("Default teams restored. The 56 default players are back on their original teams.", vm.events.first())
        assertFalse(vm.state.value.busy)
    }

    @Test fun playerProfileOpensFromListAndHistoricalScorecardWithoutEditingAccess() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val player = PlayerProfile(7, "Alice", "New team", "", "photo")
        repo.playerData.value = listOf(player)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.PLAYERS)
        vm.openPlayerProfile(7)
        assertEquals(Screen.PLAYER_PROFILE, vm.state.value.screen)
        assertEquals(player, vm.state.value.profilePlayer)
        assertEquals(Screen.PLAYERS, vm.state.value.profileBack)
        assertNull(vm.state.value.profileTeamScope)

        vm.navigate(Screen.MATCH)
        vm.openScorecardPlayer(" Alice ", "Old team")
        assertEquals(player, vm.state.value.profilePlayer)
        assertEquals(Screen.MATCH, vm.state.value.profileBack)
        vm.navigate(Screen.MATCH)
        vm.openScorecardPlayer("Deleted player", "Old team")
        assertEquals("Deleted player", vm.state.value.profilePlayer?.name)
        assertEquals(0L, vm.state.value.profilePlayer?.id)
        assertEquals("Old team", vm.state.value.profileTeamScope)
    }

    @Test fun duplicatePlayerNamesUseTheScorecardsTeam() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val first = PlayerProfile(1, "Alice", "A", "")
        val second = PlayerProfile(2, "Alice", "B", "")
        repo.playerData.value = listOf(first, second)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.openScorecardPlayer("Alice", "B")
        assertEquals(second, vm.state.value.profilePlayer)
        assertEquals("B", vm.state.value.profileTeamScope)
    }

    @Test fun tournamentManagementRequiresAdminButNotScorerApproval() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.createTournament("Cup")
        assertEquals("Admin access is required.", vm.events.first())
        vm.deleteTournament("cup")
        assertEquals("Admin access is required.", vm.events.first())
        assertTrue(repo.actions.isEmpty())

        repo.accessData.value = CloudAccess("admin@example.com", admin = true)
        advanceUntilIdle()
        vm.createTournament("Cup")
        advanceUntilIdle()
        assertEquals("Cup", vm.state.value.tournament?.tournament)
        assertEquals(0, vm.state.value.tournament?.completedMatches)
        vm.deleteTournament("cup")
        advanceUntilIdle()
        assertNull(vm.state.value.tournament)
        assertEquals(listOf("create-tournament:Cup", "delete-tournament:cup"), repo.actions)
    }

    @Test fun tournamentReassignmentPersistsAndUpdatesSelection() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(tournament = "Cup"))
        advanceUntilIdle()
        assertEquals("Cup", vm.state.value.selected!!.match.config.tournament)
        vm.assignTournament(" League ")
        advanceUntilIdle()
        assertEquals("League", repo.matchData.value.single().config.tournament)
        assertEquals("League", vm.state.value.tournament!!.tournament)
        assertFalse(vm.state.value.busy)
        vm.assignTournament("")
        advanceUntilIdle()
        assertEquals("Unassigned", vm.state.value.selected!!.match.config.tournament)
    }

    @Test fun undoReversesWicketAndPowerRunsAndCanBeRepeated() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = "", manualSelection = true))
        advanceUntilIdle()
        vm.recordDelivery(Delivery(0, 4, Extra.NONE, Dismissal.NONE, "", "B1", "A3", "A1", true))
        advanceUntilIdle()
        vm.recordDelivery(Delivery(0, 0, Extra.WIDE, Dismissal.RUN_OUT, "A1", "B1", "A3", "A1", true))
        advanceUntilIdle()
        assertEquals(5, vm.state.value.selected!!.score.current.runs)
        assertEquals(1, vm.state.value.selected!!.score.current.wickets)
        vm.undo()
        advanceUntilIdle()
        val restored = vm.state.value.selected!!.score.current
        assertEquals(8, restored.runs)
        assertEquals(0, restored.wickets)
        assertEquals("A1", restored.nonStriker)
        assertEquals(0, restored.extras)
        assertEquals(0, restored.penalties)
        vm.undo()
        advanceUntilIdle()
        assertTrue(repo.matchData.value.single().deliveries.isEmpty())
        assertEquals(0, vm.state.value.selected!!.score.current.runs)
    }

    @Test fun undoAcrossInningsAndFailedUndoPreserveState() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(overs = "1", powerOvers = ""))
        advanceUntilIdle()
        repeat(6) {
            vm.recordDelivery(Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1"))
            advanceUntilIdle()
        }
        assertEquals(2, vm.state.value.selected!!.score.innings.size)
        vm.recordDelivery(Delivery(1, 1, Extra.NONE, Dismissal.NONE, "", "A1"))
        advanceUntilIdle()
        assertNotNull(vm.state.value.selected!!.score.result)
        repo.failWrites = true
        vm.undo()
        advanceUntilIdle()
        assertEquals("Could not save: disk error", vm.events.first())
        assertNotNull(vm.state.value.selected!!.score.result)
        repo.failWrites = false
        vm.undo()
        advanceUntilIdle()
        assertNull(vm.state.value.selected!!.score.result)
        vm.undo()
        advanceUntilIdle()
        assertEquals(1, vm.state.value.selected!!.score.innings.size)
        assertEquals(5, repo.matchData.value.single().deliveries.size)
    }

    @Test fun editLastRunsAndDismissalRecomputesPowerScoreAndPreservesDetails() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = "", manualSelection = true))
        advanceUntilIdle()
        val opening = Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1", "A3", "A1", true)
        vm.recordDelivery(opening)
        advanceUntilIdle()
        vm.editLastDelivery(opening, 2, Extra.NONE, Dismissal.NONE, "")
        advanceUntilIdle()
        val corrected = repo.matchData.value.single().deliveries.single()
        assertEquals(opening.copy(runs = 2), corrected)
        assertEquals(4, vm.state.value.selected!!.score.current.runs)
        assertEquals("A3", vm.state.value.selected!!.score.current.striker)
        vm.recordDelivery(Delivery(0, 0, Extra.WIDE, Dismissal.RUN_OUT, "A1", "B1", "A3", "A1", true))
        advanceUntilIdle()
        val wicket = repo.matchData.value.single().deliveries.last()
        assertEquals(1, vm.state.value.selected!!.score.current.wickets)
        vm.editLastDelivery(wicket, 0, Extra.WIDE, Dismissal.NONE, "A1")
        advanceUntilIdle()
        val state = vm.state.value.selected!!.score.current
        assertEquals(6, state.runs)
        assertEquals(0, state.wickets)
        assertEquals("A1", state.nonStriker)
        assertEquals(0, state.penalties)
        assertEquals(corrected, repo.matchData.value.single().deliveries.first())
        assertEquals("", repo.matchData.value.single().deliveries.last().dismissed)
        vm.navigate(Screen.HOME)
        vm.openMatch(1)
        assertEquals(6, vm.state.value.selected!!.score.current.runs)
    }

    @Test fun editsValidatePreviousStateAndDoNotPersistInvalidOrFailedChanges() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = ""))
        advanceUntilIdle()
        val ball = Delivery(0, 0, Extra.NONE, Dismissal.BOWLED, "A1", "B1")
        vm.recordDelivery(ball)
        advanceUntilIdle()
        vm.editLastDelivery(ball, 0, Extra.NO_BALL, Dismissal.BOWLED, "A1")
        assertEquals("Only run out is supported on a no-ball.", vm.events.first())
        assertEquals(ball, repo.matchData.value.single().deliveries.last())
        repo.failWrites = true
        vm.editLastDelivery(ball, 0, Extra.NONE, Dismissal.NONE, "")
        advanceUntilIdle()
        assertEquals("Could not save: disk error", vm.events.first())
        assertEquals(1, vm.state.value.selected!!.score.current.wickets)
        repo.failWrites = false
        vm.editLastDelivery(ball.copy(runs = 1), 0, Extra.NONE, Dismissal.NONE, "")
        assertEquals("The last delivery changed. Open the editor again.", vm.events.first())
        assertEquals(ball, repo.matchData.value.single().deliveries.last())
    }

    @Test fun editLastDeliveryCanReopenCompletedMatchAndUpdateTournamentStats() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(overs = "1", powerOvers = "", tournament = "Cup"))
        advanceUntilIdle()
        repeat(6) {
            vm.recordDelivery(Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1"))
            advanceUntilIdle()
        }
        val winning = Delivery(1, 1, Extra.NONE, Dismissal.NONE, "", "A1")
        vm.recordDelivery(winning)
        advanceUntilIdle()
        assertNotNull(vm.state.value.selected!!.score.result)
        assertEquals(1, vm.state.value.tournament!!.completedMatches)
        vm.editLastDelivery(winning, 0, Extra.NONE, Dismissal.NONE, "")
        advanceUntilIdle()
        assertNull(vm.state.value.selected!!.score.result)
        assertEquals(0, vm.state.value.tournament!!.completedMatches)
        assertEquals(0, vm.state.value.selected!!.score.current.runs)
        assertEquals(1, vm.state.value.selected!!.score.current.legalBalls)
    }

    @Test fun editLastLegalBallToNoBallReopensInningsWithoutFreeHit() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(overs = "1", powerOvers = "", manualSelection = true))
        advanceUntilIdle()
        val first = Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1", "A2", "A3", false)
        vm.recordDelivery(first)
        advanceUntilIdle()
        repeat(5) {
            vm.recordDelivery(first)
            advanceUntilIdle()
        }
        assertEquals(2, vm.state.value.selected!!.score.innings.size)
        vm.editLastDelivery(first, 1, Extra.NO_BALL, Dismissal.NONE, "")
        advanceUntilIdle()
        val score = vm.state.value.selected!!.score
        assertEquals(1, score.innings.size)
        assertEquals(5, score.current.legalBalls)
        assertEquals(2, score.current.runs)
        assertEquals(1, score.current.extras)
        assertEquals("A2", score.current.nonStriker)
        assertEquals(6, repo.matchData.value.single().deliveries.size)
    }

    @Test fun onlineWritesRequireCurrentApprovalAndExposeCacheStatus() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        assertTrue(vm.state.value.cloudEnabled)
        vm.createMatch(setup)
        assertEquals("Sign in with an approved scorer account to make changes.", vm.events.first())
        assertTrue(repo.matchData.value.isEmpty())

        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        repo.showingCache.value = true
        advanceUntilIdle()
        assertTrue(vm.state.value.approved)
        assertEquals(true, vm.state.value.fromCache)
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        assertEquals(1L, vm.state.value.selected!!.match.revision)

        repo.accessData.value = CloudAccess("scorer@example.com", approved = false)
        advanceUntilIdle()
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1"))
        assertEquals("Sign in with an approved scorer account to make changes.", vm.events.first())
        assertTrue(repo.matchData.value.single().deliveries.isEmpty())
    }

    @Test fun unconfiguredLocalDataRemainsViewableButCannotBeEdited() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val backing = FakeRepository()
        val config = MatchConfig("A", "B", listOf("A1", "A2"), listOf("B1", "B2"), 2, emptySet())
        val existing = SavedMatch(id = 1, title = "A vs B", config = config)
        backing.matchData.value = listOf(existing)
        val local = object : ScoreRepository by backing {}
        val vm = ScoreViewModel(local)
        advanceUntilIdle()
        assertFalse(vm.state.value.cloudEnabled)
        vm.openMatch(1)
        assertEquals(existing, vm.state.value.selected?.match)
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1"))
        assertEquals("Firebase must be configured and scorer access approved to make changes.", vm.events.first())
        assertEquals(existing, backing.matchData.value.single())
        vm.createMatch(setup)
        assertEquals("Firebase must be configured and scorer access approved to make changes.", vm.events.first())
        assertEquals(listOf(existing), backing.matchData.value)
    }

    @Test fun demoSignInEnablesLocalEditingAndSignOutRestoresViewOnly() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val backing = FakeRepository()
        val local = object : ScoreRepository by backing {}
        val demo = object : DemoLogin {
            override val access = MutableStateFlow(CloudAccess())
            override fun signIn(email: String, password: String) {
                require(password == "test-only") { "Invalid demo email or password." }
                access.value = CloudAccess(email, approved = true, admin = true)
            }
            override fun signOut() { access.value = CloudAccess() }
        }
        val vm = ScoreViewModel(local, local, demo)
        advanceUntilIdle()
        vm.signIn("admin@example.com", "wrong")
        advanceUntilIdle()
        assertEquals("Sign-in failed: Invalid demo email or password.", vm.events.first())
        assertFalse(vm.state.value.approved)
        vm.signIn("admin@example.com", "test-only")
        advanceUntilIdle()
        assertTrue(vm.state.value.admin)
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        assertEquals(1, backing.matchData.value.size)
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1"))
        advanceUntilIdle()
        assertEquals(2, vm.state.value.selected!!.score.current.runs)
        assertEquals(1, backing.matchData.value.single().deliveries.size)
        vm.signOut()
        advanceUntilIdle()
        assertFalse(vm.state.value.approved)
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1"))
        assertEquals("Sign in with an approved scorer account to make changes.", vm.events.first())
        assertEquals(1, backing.matchData.value.single().deliveries.size)
    }

    @Test fun adminCanManageRequestsButViewerCannotApprove() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        repo.accessData.value = CloudAccess("viewer@example.com")
        advanceUntilIdle()
        vm.approveScorer("scorer1")
        assertEquals("Admin access is required.", vm.events.first())
        assertTrue(repo.actions.isEmpty())
        repo.accessData.value = CloudAccess("admin@example.com", admin = true)
        repo.requestData.value = listOf(ScorerAccount("scorer1", "scorer@example.com"))
        advanceUntilIdle()
        assertEquals("scorer1", vm.state.value.scorerRequests.single().uid)
        vm.approveScorer("scorer1")
        advanceUntilIdle()
        assertEquals(listOf("approve:scorer1"), repo.actions)
        vm.rejectScorer("scorer2")
        advanceUntilIdle()
        vm.revokeScorer("scorer3")
        advanceUntilIdle()
        assertEquals(listOf("approve:scorer1", "reject:scorer2", "revoke:scorer3"), repo.actions)
        repo.accessData.value = CloudAccess("viewer@example.com")
        advanceUntilIdle()
        assertFalse(vm.state.value.admin)
        assertTrue(vm.state.value.scorerRequests.isEmpty())
        assertTrue(vm.state.value.approvedScorers.isEmpty())
    }

    @Test fun viewerCanRequestScorerAccessButCannotEdit() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("viewer@example.com")
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.requestScorer()
        advanceUntilIdle()
        assertEquals("Scorer request submitted for admin approval.", vm.events.first())
        assertEquals(listOf("request"), repo.actions)
        vm.createMatch(setup)
        assertEquals("Sign in with an approved scorer account to make changes.", vm.events.first())
        repo.accessData.value = CloudAccess("viewer@example.com", approved = true)
        advanceUntilIdle()
        assertTrue(vm.state.value.approved)
    }

    @Test fun concurrentDeliveryIsAppliedToLatestScore() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = ""))
        advanceUntilIdle()
        val first = Delivery(0, 2, Extra.NONE, Dismissal.NONE, "", "B1")
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(first), revision = 2)
        vm.recordDelivery(Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1"))
        advanceUntilIdle()
        assertEquals(listOf(first, Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1")),
            repo.matchData.value.single().deliveries)
        assertEquals(3L, repo.matchData.value.single().revision)
        assertEquals(3, vm.state.value.selected!!.score.current.runs)
        assertFalse(vm.state.value.busy)
    }

    @Test fun concurrentStrikeChangeIsNotAttributedToWrongBatter() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        val first = Delivery(0, 1, Extra.NONE, Dismissal.NONE, "", "B1")
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(first), revision = 2)
        vm.recordDelivery(Delivery(0, 2, Extra.NONE, Dismissal.NONE, "", "B1"))
        advanceUntilIdle()
        assertEquals("Could not save: The batters or innings changed. Review the latest score before recording.", vm.events.first())
        assertEquals(listOf(first), repo.serverMatch!!.deliveries)
    }

    @Test fun concurrentUndoAndEditNeverTargetAnotherDelivery() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        val ball = Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1")
        vm.recordDelivery(ball)
        advanceUntilIdle()
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(ball, ball), revision = 3)
        vm.undo()
        advanceUntilIdle()
        assertEquals("Could not save: The last delivery changed. Review the latest score before undoing.", vm.events.first())
        vm.editLastDelivery(ball, 1, Extra.NONE, Dismissal.NONE, "")
        advanceUntilIdle()
        assertEquals("Could not save: The last delivery changed. Open the editor again.", vm.events.first())
        assertEquals(listOf(ball, ball), repo.serverMatch!!.deliveries)
    }

    @Test fun tournamentChangePreservesConcurrentDeliveries() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup)
        advanceUntilIdle()
        val ball = Delivery(0, 2, Extra.NONE, Dismissal.NONE, "", "B1")
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(ball), revision = 2)
        vm.assignTournament("Cup")
        advanceUntilIdle()
        assertEquals(listOf(ball), repo.serverMatch!!.deliveries)
        assertEquals("Cup", repo.serverMatch!!.config.tournament)
    }

    @Test fun concurrentDeliveryMustStillPassBowlingRules() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = ""))
        advanceUntilIdle()
        val first = Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B2")
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(first), revision = 2)
        vm.recordDelivery(Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1"))
        advanceUntilIdle()
        assertEquals("Could not save: The same bowler must finish the over.", vm.events.first())
        assertEquals(listOf(first), repo.serverMatch!!.deliveries)
    }

    @Test fun recordingDoesNotFollowRewrittenHistory() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = ""))
        advanceUntilIdle()
        val ball = Delivery(0, 0, Extra.NONE, Dismissal.NONE, "", "B1")
        vm.recordDelivery(ball)
        advanceUntilIdle()
        val corrected = ball.copy(runs = 2)
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(corrected), revision = 3)
        vm.recordDelivery(ball)
        advanceUntilIdle()
        assertEquals("Could not save: Earlier deliveries changed. Review the latest score before recording.", vm.events.first())
        assertEquals(listOf(corrected), repo.serverMatch!!.deliveries)
    }

    @Test fun concurrentNoBallDoesNotPreventLaterBowledDismissal() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repo = FakeOnlineRepository()
        repo.accessData.value = CloudAccess("scorer@example.com", approved = true)
        val vm = ScoreViewModel(repo)
        advanceUntilIdle()
        vm.navigate(Screen.SETUP)
        vm.createMatch(setup.copy(powerOvers = ""))
        advanceUntilIdle()
        val noBall = Delivery(0, 0, Extra.NO_BALL, Dismissal.NONE, "", "B1")
        repo.serverMatch = repo.serverMatch!!.copy(deliveries = listOf(noBall), revision = 2)
        val bowled = Delivery(0, 0, Extra.NONE, Dismissal.BOWLED, "A1", "B1")
        vm.recordDelivery(bowled)
        advanceUntilIdle()
        assertEquals(listOf(noBall, bowled), repo.serverMatch!!.deliveries)
    }

    private class FakeOnlineRepository : OnlineScoreRepository {
        val matchData = MutableStateFlow<List<SavedMatch>>(emptyList())
        val tournamentData = MutableStateFlow<List<Tournament>>(emptyList())
        val teamData = MutableStateFlow<List<String>>(emptyList())
        val accessData = MutableStateFlow(CloudAccess())
        val requestData = MutableStateFlow<List<ScorerAccount>>(emptyList())
        val approvedData = MutableStateFlow<List<ScorerAccount>>(emptyList())
        val actions = mutableListOf<String>()
        override val showingCache = MutableStateFlow<Boolean?>(null)
        var serverMatch: SavedMatch? = null
        override fun matches() = matchData
        override fun tournaments() = tournamentData
        override suspend fun createTournament(name: String): String {
            actions.add("create-tournament:$name")
            val id = name.lowercase()
            tournamentData.value += Tournament(id, name)
            return id
        }
        override suspend fun deleteTournament(id: String) {
            actions.add("delete-tournament:$id")
            tournamentData.value = tournamentData.value.filterNot { it.id == id }
        }
        override fun teams() = teamData
        override suspend fun createTeam(name: String): Boolean {
            if (teamData.value.any { it.equals(name, true) }) return false
            teamData.value = teamData.value + name
            return true
        }
        override suspend fun deleteTeam(name: String) {
            teamData.value = teamData.value.filterNot { it.equals(name, true) }
        }
        override suspend fun renameTeam(oldName: String, newName: String) {
            teamData.value = teamData.value.map { if (it == oldName) newName else it }
        }
        override fun players() = MutableStateFlow<List<PlayerProfile>>(emptyList())
        override fun access() = accessData
        override suspend fun signIn(email: String, password: String) = Unit
        override suspend fun register(email: String, password: String) = Unit
        override suspend fun resendVerification() = Unit
        override suspend fun resetPassword(email: String) = Unit
        override fun signOut() { accessData.value = CloudAccess() }
        override suspend fun requestScorerAccess() { actions.add("request") }
        override fun scorerRequests() = requestData
        override fun approvedScorers() = approvedData
        override suspend fun approveScorer(uid: String) { actions.add("approve:$uid") }
        override suspend fun rejectScorer(uid: String) { actions.add("reject:$uid") }
        override suspend fun revokeScorer(uid: String) { actions.add("revoke:$uid") }
        override suspend fun importLocal(local: ScoreRepository) = 0
        override suspend fun restoreDefaultTeams() { actions.add("restore-defaults") }
        override suspend fun saveMatch(match: SavedMatch): Long {
            check(serverMatch == null)
            serverMatch = match.copy(id = 1, revision = 1)
            matchData.value = listOf(serverMatch!!)
            return 1
        }
        override suspend fun updateMatch(id: Long, change: MatchChange): SavedMatch {
            val current = checkNotNull(serverMatch)
            val result = change.applyTo(current)
            val updated = if (result == current) current else result.copy(revision = current.revision + 1)
            serverMatch = updated
            matchData.value = listOf(updated)
            return updated
        }
        override suspend fun savePlayer(player: PlayerProfile) = 1L
        override suspend fun deletePlayer(id: Long) = Unit
    }

    private class FakeRepository : OnlineScoreRepository {
        val matchData = MutableStateFlow<List<SavedMatch>>(emptyList())
        val playerData = MutableStateFlow<List<PlayerProfile>>(emptyList())
        val teamData = MutableStateFlow<List<String>>(emptyList())
        var failWrites = false
        override val showingCache = MutableStateFlow<Boolean?>(false)
        override fun access() = MutableStateFlow(CloudAccess("scorer@example.com", approved = true))
        override suspend fun signIn(email: String, password: String) = Unit
        override suspend fun register(email: String, password: String) = Unit
        override suspend fun resendVerification() = Unit
        override suspend fun resetPassword(email: String) = Unit
        override fun signOut() = Unit
        override suspend fun requestScorerAccess() = Unit
        override fun scorerRequests() = MutableStateFlow<List<ScorerAccount>>(emptyList())
        override fun approvedScorers() = MutableStateFlow<List<ScorerAccount>>(emptyList())
        override suspend fun approveScorer(uid: String) = Unit
        override suspend fun rejectScorer(uid: String) = Unit
        override suspend fun revokeScorer(uid: String) = Unit
        override suspend fun importLocal(local: ScoreRepository) = 0
        override fun matches() = matchData
        override fun players() = playerData
        override fun teams() = teamData
        override suspend fun createTeam(name: String): Boolean {
            if (teamData.value.any { it.equals(name, true) }) return false
            teamData.value = teamData.value + name
            return true
        }
        override suspend fun deleteTeam(name: String) {
            if (failWrites) error("disk error")
            teamData.value = teamData.value.filterNot { it.equals(name, true) }
            playerData.value = playerData.value.map {
                if (it.team.trim().equals(name, true)) it.copy(team = "") else it
            }
        }
        override suspend fun renameTeam(oldName: String, newName: String) {
            if (failWrites) error("disk error")
            check(teamData.value.any { it == oldName }) { "Team no longer exists." }
            check(teamData.value.none { it != oldName && it.equals(newName, true) }) { "This team already exists." }
            teamData.value = teamData.value.map { if (it == oldName) newName else it }
            playerData.value = playerData.value.map {
                if (it.team.trim().equals(oldName, true)) it.copy(team = newName) else it
            }
        }
        override suspend fun saveMatch(match: SavedMatch): Long {
            if (failWrites) error("disk error")
            val saved = match.copy(id = if (match.id == 0L) 1 else match.id, revision = match.revision + 1)
            matchData.value = matchData.value.filterNot { it.id == saved.id } + saved
            return saved.id
        }
        override suspend fun updateMatch(id: Long, change: MatchChange): SavedMatch {
            val current = matchData.value.first { it.id == id }
            val changed = change.applyTo(current)
            if (changed == current) return current
            saveMatch(changed)
            return matchData.value.first { it.id == id }
        }
        override suspend fun savePlayer(player: PlayerProfile): Long {
            if (failWrites) error("disk error")
            val id = if (player.id == 0L) (playerData.value.maxOfOrNull { it.id } ?: 0L) + 1 else player.id
            playerData.value = playerData.value.filterNot { it.id == id } + player.copy(id = id)
            return id
        }
        override suspend fun deletePlayer(id: Long) {
            playerData.value = playerData.value.filterNot { it.id == id }
        }
    }
}
