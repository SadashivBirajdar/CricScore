package com.sadashiv.cricscore.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf

data class SavedMatch(
    val id: Long = 0,
    val title: String,
    val config: MatchConfig,
    val deliveries: List<Delivery> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val revision: Long = 0,
    val updatedAt: Long = 0,
    val pendingSync: Boolean = false,
    val videoId: String = ""
)

data class PlayerProfile(
    val id: Long = 0,
    val name: String,
    val team: String,
    val role: String,
    val logoUri: String = ""
)

interface ScoreRepository {
    suspend fun restoreDefaultTeams() { error("Resetting default teams is not supported.") }
    fun matches(): Flow<List<SavedMatch>>
    fun players(): Flow<List<PlayerProfile>>
    fun teams(): Flow<List<String>>
    fun teamLogos(): Flow<Map<String, String>> = flowOf(emptyMap())
    suspend fun createTeam(name: String): Boolean
    suspend fun saveTeamLogo(team: String, uri: String) {
        error("Team logos are not supported.")
    }
    suspend fun renameTeam(oldName: String, newName: String)
    suspend fun deleteTeam(name: String)
    suspend fun saveMatch(match: SavedMatch): Long
    suspend fun updateMatch(id: Long, change: MatchChange): SavedMatch {
        val current = matches().first().firstOrNull { it.id == id } ?: error("Match is not available.")
        val updated = change.applyTo(current)
        if (updated != current) saveMatch(updated)
        return updated
    }
    suspend fun savePlayer(player: PlayerProfile): Long
    suspend fun updatePlayerDetails(id: Long, name: String, role: String, logoUri: String? = null): String {
        val player = players().first().firstOrNull { it.id == id } ?: error("Player is no longer available.")
        val photo = logoUri ?: player.logoUri
        savePlayer(player.copy(name = name, role = role, logoUri = photo))
        return photo
    }
    suspend fun updatePlayerTeam(id: Long, expectedTeam: String, team: String) {
        val player = players().first().firstOrNull { it.id == id } ?: error("Player is no longer available.")
        check(player.team == expectedTeam) { "The player's team changed. Review the latest team and try again." }
        savePlayer(player.copy(team = team))
    }
    suspend fun deletePlayer(id: Long)
}

data class CloudAccess(
    val email: String? = null,
    val approved: Boolean = false,
    val message: String? = null,
    val admin: Boolean = false,
    val requestPending: Boolean = false
)

data class ScorerAccount(val uid: String, val email: String)

interface DemoLogin {
    val access: StateFlow<CloudAccess>
    fun signIn(email: String, password: String)
    fun signOut()
}

interface OnlineScoreRepository : ScoreRepository {
    fun tournaments(): Flow<List<Tournament>> = flowOf(emptyList())
    suspend fun createTournament(name: String): String = error("Tournaments are not supported.")
    suspend fun deleteTournament(id: String) { error("Tournaments are not supported.") }
    suspend fun seedPlayoffs(id: String) { error("Playoffs are not supported.") }
    suspend fun setLiveVideo(id: Long, videoId: String) { error("Live video is not supported.") }
    val showingCache: StateFlow<Boolean?>
    fun schedulePendingMatchSync() {}
    fun access(): Flow<CloudAccess>
    suspend fun signIn(email: String, password: String)
    suspend fun register(email: String, password: String)
    suspend fun resendVerification()
    suspend fun resetPassword(email: String)
    fun signOut()
    suspend fun requestScorerAccess()
    fun scorerRequests(): Flow<List<ScorerAccount>>
    fun approvedScorers(): Flow<List<ScorerAccount>>
    suspend fun approveScorer(uid: String)
    suspend fun rejectScorer(uid: String)
    suspend fun revokeScorer(uid: String)
    suspend fun importLocal(local: ScoreRepository): Int
}
