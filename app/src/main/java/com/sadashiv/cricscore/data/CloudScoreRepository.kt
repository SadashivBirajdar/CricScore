package com.sadashiv.cricscore.data

import android.content.Context
import android.net.Uri
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Transaction
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageMetadata
import com.sadashiv.cricscore.domain.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await
import java.security.SecureRandom
import java.util.UUID
import java.security.MessageDigest
import java.util.Locale

class CloudScoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val context: Context,
    private val localSync: RoomScoreRepository
) : OnlineScoreRepository {
    private val random = SecureRandom()
    private val cacheState = MutableStateFlow<Boolean?>(null)
    override val showingCache = cacheState.asStateFlow()
    override fun schedulePendingMatchSync() = PendingMatchSyncWorker.enqueue(context)
    private fun newId(): Long {
        var id: Long
        do { id = random.nextLong().ushr(1) % 1_000_000_000_000_000_000L } while (id == 0L)
        return id
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun access(): Flow<CloudAccess> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { current -> trySend(current.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }.flatMapLatest { user ->
        if (user == null) flowOf(CloudAccess())
        else combine(
            role(db.collection("scorers").document(user.uid)),
            role(db.collection("admins").document(user.uid)),
            role(db.collection("scorerRequests").document(user.uid))
        ) { scorer, admin, request ->
            CloudAccess(email = user.email, approved = scorer.present, admin = admin.present,
                requestPending = request.present,
                message = scorer.error ?: admin.error ?: request.error)
        }
    }

    private data class RoleState(val present: Boolean = false, val error: String? = "Connect to verify account access.")

    private fun role(ref: DocumentReference): Flow<RoleState> = callbackFlow {
        trySend(RoleState())
        val listener = ref.addSnapshotListener(MetadataChanges.INCLUDE) { doc, error ->
            when {
                error != null -> trySend(RoleState(error = "Could not verify account access: ${error.message}"))
                doc != null && !doc.metadata.isFromCache -> trySend(RoleState(doc.exists(), null))
                else -> trySend(RoleState())
            }
        }
        awaitClose { listener.remove() }
    }

    override suspend fun signIn(email: String, password: String) {
        auth.signInWithEmailAndPassword(email.trim(), password).await()
    }

    override suspend fun register(email: String, password: String) {
        auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val user = checkNotNull(auth.currentUser) { "Account created, but sign-in was not completed." }
        try {
            user.sendEmailVerification().await()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            throw IllegalStateException("Account created, but verification email could not be sent. Use Resend verification email.", error)
        }
    }

    override suspend fun resendVerification() {
        val user = checkNotNull(auth.currentUser) { "Sign in first." }
        user.sendEmailVerification().await()
    }

    override suspend fun resetPassword(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    override fun signOut() = auth.signOut()

    override suspend fun requestScorerAccess() {
        val user = checkNotNull(auth.currentUser) { "Sign in to request scorer access." }
        user.reload().await()
        check(user.isEmailVerified) { "Verify your email address before requesting scorer access." }
        user.getIdToken(true).await()
        val email = checkNotNull(user.email) { "Your account has no email address." }
        val request = db.collection("scorerRequests").document(user.uid)
        db.runTransaction { tx ->
            check(!tx.get(request).exists()) { "Your scorer request is already pending." }
            tx.set(request, mapOf("email" to email))
        }.await()
    }

    override fun scorerRequests(): Flow<List<ScorerAccount>> = accounts("scorerRequests")

    override fun approvedScorers(): Flow<List<ScorerAccount>> = accounts("scorers")

    private fun accounts(collection: String): Flow<List<ScorerAccount>> = callbackFlow {
        val listener = db.collection(collection).addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            if (snapshot != null) trySend(snapshot.documents.map {
                ScorerAccount(it.id, it.getString("email") ?: it.id)
            }.sortedBy { it.email.lowercase() })
        }
        awaitClose { listener.remove() }
    }

    override suspend fun approveScorer(uid: String) {
        val request = db.collection("scorerRequests").document(uid)
        val scorer = db.collection("scorers").document(uid)
        db.runTransaction { tx ->
            val requestSnapshot = tx.get(request)
            val scorerSnapshot = tx.get(scorer)
            check(requestSnapshot.exists()) { "This request is no longer available." }
            if (!scorerSnapshot.exists()) {
                tx.set(scorer, mapOf("email" to requireNotNull(requestSnapshot.getString("email"))))
            }
            tx.delete(request)
        }.await()
    }

    override suspend fun rejectScorer(uid: String) {
        val ref = db.collection("scorerRequests").document(uid)
        db.runTransaction { tx ->
            check(tx.get(ref).exists()) { "This request is no longer available." }
            tx.delete(ref)
        }.await()
    }

    override suspend fun revokeScorer(uid: String) {
        val ref = db.collection("scorers").document(uid)
        db.runTransaction { tx ->
            check(tx.get(ref).exists()) { "This scorer is no longer approved." }
            tx.delete(ref)
        }.await()
    }

    override suspend fun importLocal(local: ScoreRepository): Int {
        val preferences = context.getSharedPreferences("cloud_import", Context.MODE_PRIVATE)
        val installation = preferences.getString("installation", null) ?: UUID.randomUUID().toString().also {
            check(preferences.edit().putString("installation", it).commit()) { "Could not save import identifier." }
        }
        var imported = 0
        for (team in local.teams().first()) {
            if (createTeam(team)) imported++
        }
        val players = local.players().first()
        val matches = local.matches().first()
        for (player in players) {
            val id = newId()
            val marker = db.collection("imports").document(installation).collection("items").document("player-${player.id}")
            val target = db.collection("players").document(id.toString())
            val added = db.runTransaction { tx ->
                if (tx.get(marker).exists()) false
                else {
                    check(!tx.get(target).exists()) { "Import ID conflict. Try again." }
                    tx.set(target, mapOf("name" to player.name, "team" to player.team, "role" to player.role))
                    tx.set(marker, mapOf("target" to id.toString()))
                    true
                }
            }.await()
            if (added) imported++
        }
        for (match in matches) {
            val id = newId()
            val marker = db.collection("imports").document(installation).collection("items").document("match-${match.id}")
            val target = db.collection("matches").document(id.toString())
            val added = db.runTransaction { tx ->
                if (tx.get(marker).exists()) false
                else {
                    check(!tx.get(target).exists()) { "Import ID conflict. Try again." }
                    val cup = tx.get(tournamentDocs.document(tournamentKey(match.config.tournament)))
                    val config = if (cup.exists()) {
                        check(cup.getString("status") == "active" && !cup.contains("seeds")) {
                            "Cannot import a match into a deleted or seeded tournament."
                        }
                        match.config.copy(tournament = requireNotNull(cup.getString("name")), tournamentId = cup.id)
                    } else match.config
                    if (cup.exists()) advanceLeagueVersion(tx, cup)
                    tx.set(target, matchFields(match.copy(config = config), 1L, System.currentTimeMillis()))
                    tx.set(marker, mapOf("target" to id.toString()))
                    true
                }
            }.await()
            if (added) imported++
        }
        return imported
    }

    private val matchDocs get() = db.collection("matches")
    private val tournamentDocs get() = db.collection("tournaments")
    private val playoffStages = listOf(MatchStage.SEMI_1, MatchStage.SEMI_2, MatchStage.FINAL)

    override fun tournaments(): Flow<List<Tournament>> = callbackFlow {
        val listener = tournamentDocs.addSnapshotListener { snapshot, error ->
            if (error != null) close(error)
            else if (snapshot != null) trySend(snapshot.documents.map(::decodeTournament))
        }
        awaitClose { listener.remove() }
    }

    private fun decodeTournament(doc: DocumentSnapshot): Tournament {
        val seeds = (doc.get("seeds") as? List<*>)?.filterIsInstance<String>().orEmpty()
        return Tournament(doc.id, requireNotNull(doc.getString("name")),
            deleting = doc.getString("status") == "deleting", deleted = doc.getString("status") == "deleted",
            seeds = seeds, slots = playoffStages.mapNotNull { stage ->
                doc.getString(stage.name)?.toLongOrNull()?.let { stage to it }
            }.toMap())
    }

    override suspend fun createTournament(name: String): String {
        val trimmed = name.trim()
        require(trimmed.length in 1..120 && !trimmed.equals("Unassigned", true)) { "Enter a tournament name (up to 120 characters)." }
        val id = tournamentKey(trimmed)
        val ref = tournamentDocs.document(id)
        db.runTransaction { tx ->
            check(!tx.get(ref).exists()) { "This tournament name is already in use or was previously deleted." }
            tx.set(ref, mapOf("name" to trimmed, "status" to "active"))
        }.await()
        return id
    }

    private suspend fun tournamentMatches(tournament: Tournament): List<SavedMatch> =
        matchDocs.get(Source.SERVER).await().documents.map(::decodeMatch).filter {
            it.config.tournamentId == tournament.id || (it.config.tournamentId.isEmpty() &&
                it.config.tournament.equals(tournament.name, true))
        }

    override suspend fun deleteTournament(id: String) {
        val ref = tournamentDocs.document(id)
        val tournament = db.runTransaction { tx ->
            val current = decodeTournament(tx.get(ref))
            if (!current.deleted && !current.deleting) tx.update(ref, "status", "deleting")
            current
        }.await()
        if (tournament.deleted) return
        // Match writes are frozen before taking the deletion snapshot.
        for (match in tournamentMatches(tournament)) {
            if (match.config.tournamentId.isNotEmpty()) continue
            val matchRef = matchDocs.document(match.id.toString())
            db.runTransaction { tx ->
                val doc = tx.get(matchRef)
                if (doc.exists()) {
                    val latest = decodeMatch(doc)
                    if (latest.config.tournamentId.isEmpty() && latest.config.tournament.equals(tournament.name, true)) {
                        tx.update(matchRef, mapOf("tournamentId" to id, "stage" to MatchStage.LEAGUE.name))
                    }
                }
            }.await()
        }
        while (true) {
            val page = matchDocs.whereEqualTo("tournamentId", id).limit(10).get(Source.SERVER).await()
            if (page.isEmpty) break
            val batch = db.batch()
            page.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
        }
        ref.set(mapOf("name" to tournament.name, "status" to "deleted")).await()
    }

    override suspend fun seedPlayoffs(id: String) {
        val ref = tournamentDocs.document(id)
        val initial = ref.get(Source.SERVER).await()
        val tournament = decodeTournament(initial)
        check(!tournament.deleting && !tournament.deleted && tournament.seeds.isEmpty()) {
            "Playoff seeding is no longer available."
        }
        val league = tournamentMatches(tournament).filter { it.config.stage == MatchStage.LEAGUE }
        val slots = playoffStages.associateWith { newId().toString() }
        db.runTransaction { tx ->
            val snapshot = tx.get(ref)
            val latest = decodeTournament(snapshot)
            check(!latest.deleting && !latest.deleted && latest.seeds.isEmpty()) { "Playoff seeding is no longer available." }
            check(snapshot.getLong("leagueVersion") == initial.getLong("leagueVersion")) {
                "League fixtures changed while seeding. Review the points table and try again."
            }
            val matches = league.map { tx.get(matchDocs.document(it.id.toString())) }
                .filter { it.exists() }.map(::decodeMatch)
            check(matches.size == league.size && matches.all { Cricket.calculate(it.config, it.deliveries).result != null }) {
                "Complete and sync all league fixtures before seeding playoffs."
            }
            val seeds = TournamentTable.calculate(matches.map { it.copy(config = it.config.copy(tournament = latest.name)) })
                .singleOrNull()?.teams?.take(4)?.map { it.team }.orEmpty()
            check(seeds.size == 4) { "At least four teams must play in the league before seeding playoffs." }
            tx.update(ref, mapOf("seeds" to seeds) + slots.mapKeys { it.key.name })
        }.await()
    }

    private fun advanceLeagueVersion(tx: Transaction, cup: DocumentSnapshot) {
        check(cup.getString("status") == "active" && !cup.contains("seeds")) {
        "This tournament is not accepting league matches."
        }
        tx.update(cup.reference, "leagueVersion", (cup.getLong("leagueVersion") ?: 0L) + 1L)
    }

    override suspend fun setLiveVideo(id: Long, videoId: String) {
        require(videoId.isEmpty() || YouTubeVideo.isValidId(videoId)) { "Enter a valid YouTube Live link." }
        db.runTransaction { tx ->
            val ref = matchDocs.document(id.toString())
            check(tx.get(ref).exists()) { "Sync the match before publishing live video." }
            tx.update(ref, "videoId", videoId)
        }.await()
    }

    override fun matches(): Flow<List<SavedMatch>> = combine(remoteMatches(), localSync.pendingMatches(), tournaments()) { remote, pending, tournaments ->
        fun visible(match: SavedMatch) = tournaments.none {
            (it.deleted || it.deleting) && (it.id == match.config.tournamentId ||
                (match.config.tournamentId.isEmpty() && it.name.equals(match.config.tournament, true)))
        }
        val merged = remote.associateBy { it.id }.toMutableMap()
        pending.forEach { entity ->
            val queued = entity.toSavedMatch()
            val current = merged[queued.id]
            if (current == null || queued.updatedAt >= current.updatedAt) {
                merged[queued.id] = queued.copy(config = queued.config.copy(
                    tournamentId = current?.config?.tournamentId ?: queued.config.tournamentId),
                    videoId = current?.videoId.orEmpty())
            }
        }
        merged.values.filter(::visible).sortedByDescending { it.createdAt }
    }

    private fun remoteMatches(): Flow<List<SavedMatch>> = callbackFlow {
        val listener = db.collection("matches").addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            if (snapshot != null) {
                cacheState.value = snapshot.metadata.isFromCache
                try {
                    trySend(snapshot.documents.map { doc ->
                        decodeMatch(doc)
                    }.sortedByDescending { it.createdAt })
                } catch (e: Exception) { close(e) }
            }
        }
        awaitClose { listener.remove() }
    }

    override fun players(): Flow<List<PlayerProfile>> = callbackFlow {
        val listener = db.collection("players").addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            if (snapshot != null) {
                try {
                    trySend(snapshot.documents.map { doc ->
                        PlayerProfile(doc.id.toLong(), requireNotNull(doc.getString("name")),
                            requireNotNull(doc.getString("team")), requireNotNull(doc.getString("role")),
                            doc.getString("photoUrl").orEmpty())
                    }.sortedBy { it.name.lowercase() })
                } catch (e: Exception) { close(e) }
            }
        }
        awaitClose { listener.remove() }
    }

    override fun teams(): Flow<List<String>> = callbackFlow {
        val listener = db.collection("teams").addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            if (snapshot != null) {
                try {
                    trySend(snapshot.documents.map { requireNotNull(it.getString("name")) }
                        .sortedWith(String.CASE_INSENSITIVE_ORDER))
                } catch (error: Exception) { close(error) }
            }
        }
        awaitClose { listener.remove() }
    }

    override fun teamLogos(): Flow<Map<String, String>> = callbackFlow {
        val listener = db.collection("teams").addSnapshotListener { snapshot, error ->
            if (error != null) { close(error); return@addSnapshotListener }
            if (snapshot != null) {
                try {
                    trySend(snapshot.documents.mapNotNull { document ->
                        val name = document.getString("name")
                        val logo = document.getString("logoUrl")
                        if (name.isNullOrBlank() || logo.isNullOrBlank()) null else name to logo
                    }.toMap())
                } catch (error: Exception) { close(error) }
            }
        }
        awaitClose { listener.remove() }
    }

    override suspend fun createTeam(name: String): Boolean {
        val ref = teamRef(name)
        return db.runTransaction { tx ->
            if (tx.get(ref).exists()) false
            else {
                tx.set(ref, mapOf("name" to name.trim(), "revision" to 0L))
                true
            }
        }.await()
    }

    override suspend fun restoreDefaultTeams() {
        val uid = checkNotNull(auth.currentUser?.uid) { "Sign in as an admin to reset default teams." }
        check(db.collection("admins").document(uid).get(Source.SERVER).await().exists()) {
            "Admin access is required."
        }
        val players = db.collection("players").get(Source.SERVER).await().documents.map { doc ->
            PlayerProfile(doc.id.toLong(), requireNotNull(doc.getString("name")),
                requireNotNull(doc.getString("team")), requireNotNull(doc.getString("role")),
                doc.getString("photoUrl").orEmpty())
        }
        val restored = DefaultPlayers.restoration(players)
        DefaultPlayers.rosters.keys.forEach { createTeam(it) }
        val previous = players.associateBy { it.id }
        restored.forEach { player ->
            if (player.id == 0L) {
                // Recheck names in a transaction to keep concurrent resets from creating duplicates.
                val id = defaultPlayerId(player.name)
                val ref = db.collection("players").document(id.toString())
                db.runTransaction { tx ->
                    val current = tx.get(ref)
                    check(!current.exists() ||
                        current.getString("name")?.trim()?.equals(player.name, true) == true) {
                        "A player ID conflict occurred. Review the player list before retrying."
                    }
                    check(!current.exists() || current.getString("team") == player.team) {
                        "A default player's team changed during the reset. Retry to finish."
                    }
                    val targetRef = teamRef(player.team)
                    val target = tx.get(targetRef)
                    check(target.exists()) { "A default team was removed. Retry the reset." }
                    if (!current.exists()) {
                        tx.set(ref, mapOf("name" to player.name, "team" to player.team, "role" to ""))
                        tx.update(targetRef, "revision", (target.getLong("revision") ?: 0L) + 1L)
                    }
                }.await()
            } else {
                val oldTeam = previous.getValue(player.id).team
                if (oldTeam != player.team) updatePlayerTeam(player.id, oldTeam, player.team)
            }
        }
    }

    private fun defaultPlayerId(name: String): Long {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest(("default-player:" + name.lowercase(Locale.ROOT)).toByteArray(Charsets.UTF_8))
        return java.nio.ByteBuffer.wrap(bytes).long.ushr(1) % 999_999_999_999_999_999L + 1L
    }

    private fun teamRef(name: String): DocumentReference {
        val normalized = name.trim().lowercase(Locale.ROOT)
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return db.collection("teams").document(digest)
    }

    override suspend fun renameTeam(oldName: String, newName: String) {
        val oldRef = teamRef(oldName)
        val newRef = teamRef(newName)
        val oldSnapshot = oldRef.get(Source.SERVER).await()
        check(oldSnapshot.exists()) { "Team no longer exists." }
        val revision = oldSnapshot.getLong("revision") ?: 0L
        val members = db.collection("players").get(Source.SERVER).await().documents
            .filter { it.getString("team")?.trim()?.equals(oldName.trim(), ignoreCase = true) == true }
        check(members.size <= 450) { "Too many players to rename this team safely." }
        db.runTransaction { tx ->
            val current = tx.get(oldRef)
            check(current.exists() && (current.getLong("revision") ?: 0L) == revision &&
                current.getString("name") == oldSnapshot.getString("name")) {
                "Team changed. Review it and try again."
            }
            if (oldRef != newRef) check(!tx.get(newRef).exists()) { "This team already exists." }
            val players = members.map { tx.get(it.reference) }
            check(players.all { it.exists() && it.getString("team")?.trim()?.equals(oldName.trim(), true) == true }) {
                "Team membership changed. Review it and try again."
            }
            if (oldRef != newRef) tx.delete(oldRef)
            tx.set(newRef, mapOf(
                "name" to newName.trim(),
                "revision" to revision + 1,
                "logoUrl" to oldSnapshot.getString("logoUrl").orEmpty()
            ))
            players.forEach { tx.update(it.reference, "team", newName.trim()) }
        }.await()
    }

    override suspend fun saveTeamLogo(team: String, uri: String) {
        val ref = teamRef(team)
        val snapshot = ref.get(Source.SERVER).await()
        check(snapshot.exists()) { "Team no longer exists." }
        val revision = snapshot.getLong("revision") ?: 0L
        val previousUrl = snapshot.getString("logoUrl").orEmpty()
        if (uri.isBlank()) {
            db.runTransaction { tx ->
                val current = tx.get(ref)
                check(current.exists() && (current.getLong("revision") ?: 0L) == revision) {
                    "Team changed. Review it and try again."
                }
                tx.update(ref, mapOf("logoUrl" to "", "revision" to revision + 1))
            }.await()
            if (previousUrl.isNotBlank()) {
                try {
                    deleteStoredLogo(previousUrl)
                } catch (error: Exception) {
                    throw IllegalStateException("Logo was cleared, but its old image could not be removed.", error)
                }
            }
            return
        }

        val selectedUri = Uri.parse(uri)
        val contentType = context.contentResolver.getType(selectedUri)?.lowercase(Locale.ROOT)
        val extension = when (contentType) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> error("Choose a JPEG, PNG, or WebP image.")
        }
        val storageRef = FirebaseStorage.getInstance().reference
            .child("team-logos/${ref.id}/${UUID.randomUUID()}.$extension")
        val metadata = StorageMetadata.Builder().setContentType(contentType).build()
        storageRef.putFile(selectedUri, metadata).await()
        val downloadUrl = storageRef.downloadUrl.await().toString()
        try {
            db.runTransaction { tx ->
                val current = tx.get(ref)
                check(current.exists() && (current.getLong("revision") ?: 0L) == revision) {
                    "Team changed. Review it and try again."
                }
                tx.update(ref, mapOf("logoUrl" to downloadUrl, "revision" to revision + 1))
            }.await()
        } catch (error: Exception) {
            try {
                storageRef.delete().await()
            } catch (cleanupError: Exception) {
                error.addSuppressed(cleanupError)
            }
            throw error
        }
        if (previousUrl.isNotBlank()) {
            try {
                deleteStoredLogo(previousUrl)
            } catch (error: Exception) {
                throw IllegalStateException("Logo was saved, but its previous image could not be removed.", error)
            }
        }
    }

    private suspend fun deleteStoredLogo(url: String) {
        FirebaseStorage.getInstance().getReferenceFromUrl(url).delete().await()
    }

    override suspend fun deleteTeam(name: String) {
        val ref = teamRef(name)
        val logoUrl = ref.get(Source.SERVER).await().getString("logoUrl").orEmpty()
        db.runTransaction { tx ->
            val team = tx.get(ref)
            if (team.exists()) tx.delete(ref)
        }.await()
        try {
            val players = db.collection("players").get(Source.SERVER).await().documents
                .filter { it.getString("team")?.trim()?.equals(name.trim(), ignoreCase = true) == true }
            players.forEach { player ->
                db.runTransaction { tx ->
                    val team = tx.get(ref)
                    val current = tx.get(player.reference)
                    check(!team.exists()) { "The team was recreated; review its players before retrying." }
                    if (current.getString("team")?.trim()?.equals(name.trim(), ignoreCase = true) == true)
                        tx.update(player.reference, "team", "")
                }.await()
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            throw IllegalStateException("Team removal was interrupted: ${error.message}. Review the team and retry if needed.", error)
        }
        if (logoUrl.isNotBlank()) {
            try {
                deleteStoredLogo(logoUrl)
            } catch (error: Exception) {
                throw IllegalStateException("Team was deleted, but its logo could not be removed from Firebase Storage.", error)
            }
        }
    }

    override suspend fun saveMatch(match: SavedMatch): Long {
        val config = match.config
        if (match.id == 0L && config.tournamentId.isEmpty()) {
            require(config.tournament == "Unassigned" && config.stage == MatchStage.LEAGUE) {
                "Select an active tournament that is accepting fixtures."
            }
        }
        if (match.id == 0L && config.stage != MatchStage.LEAGUE) return createPlayoffMatch(match)
        val id = if (match.id == 0L) newId() else match.id
        val ref = db.collection("matches").document(id.toString())
        val updatedAt = System.currentTimeMillis()
        val saved = match.copy(id = id, revision = match.revision + 1, updatedAt = updatedAt)
        try {
            db.runTransaction { transaction ->
                val current = transaction.get(ref)
                if (match.id == 0L) {
                    check(!current.exists()) { "Match ID conflict. Try again." }
                } else {
                    check(current.exists() && current.getLong("revision") == match.revision) {
                        "This match changed on another device. Reload the latest score and try again."
                    }
                }
                if (match.id == 0L && config.tournamentId.isNotEmpty()) {
                    advanceLeagueVersion(transaction, transaction.get(tournamentDocs.document(config.tournamentId)))
                }
                transaction.set(ref, matchFields(saved, saved.revision, updatedAt), SetOptions.merge())
            }.await()
        } catch (error: Exception) {
            if (error is CancellationException || config.tournamentId.isNotEmpty() || !shouldQueueMatchWrite(error)) throw error
            queuePending(saved)
        }

        return id
    }

    private suspend fun createPlayoffMatch(match: SavedMatch): Long {
        val config = match.config
        return db.runTransaction { tx ->
            val tournament = decodeTournament(tx.get(tournamentDocs.document(config.tournamentId)))
            check(!tournament.deleting && !tournament.deleted) { "The tournament is no longer active." }
            val id = tournament.slots[config.stage] ?: error("Seed the playoffs before scheduling fixtures.")
            val ref = matchDocs.document(id.toString())
            check(!tx.get(ref).exists()) { "This playoff fixture has already been created." }
            val semis = if (config.stage == MatchStage.FINAL) {
                playoffStages.filter { it != MatchStage.FINAL }.mapNotNull { stage ->
                    val doc = tx.get(matchDocs.document(tournament.slots.getValue(stage).toString()))
                    if (doc.exists()) decodeMatch(doc) else null
                }
            } else emptyList()
            val fixture = tournament.bracket(semis).single { it.stage == config.stage }
            val expected = setOf(fixture.first, fixture.second)
            check(null !in expected && setOf(config.team1, config.team2) == expected) {
                "The playoff teams changed or are not yet known. Return to the bracket."
            }
            tx.set(ref, matchFields(match, 1, System.currentTimeMillis()))
            id
        }.await()
    }

    private suspend fun assignTournament(id: Long, name: String): SavedMatch {
        check(localSync.pendingMatch(id) == null) { "Sync the match before changing its tournament." }
        return db.runTransaction { tx ->
            val ref = matchDocs.document(id.toString())
            val doc = tx.get(ref)
            check(doc.exists()) { "Match is not available." }
            val current = decodeMatch(doc)
            check(current.config.tournamentId.isEmpty()) { "This match is already part of a managed tournament." }
            val source = tx.get(tournamentDocs.document(tournamentKey(current.config.tournament)))
            check(!source.exists() || (source.getString("status") == "active" && !source.contains("seeds"))) {
                "This tournament is no longer accepting fixture changes."
            }
            val destination = if (name == "Unassigned") null else {
                val destination = tx.get(tournamentDocs.document(tournamentKey(name)))
                check(destination.exists()) { "Ask an admin to add this tournament first." }
                destination
            }
            val cup = destination?.let(::decodeTournament)
            val config = current.config.copy(tournament = cup?.name ?: name, tournamentId = cup?.id.orEmpty())
            if (config == current.config) current else {
                val updated = current.copy(config = config, revision = current.revision + 1, updatedAt = System.currentTimeMillis())
                if (destination != null) advanceLeagueVersion(tx, destination)
                if (source.exists() && source.id != destination?.id) advanceLeagueVersion(tx, source)
                tx.set(ref, matchFields(updated, updated.revision, updated.updatedAt), SetOptions.merge())
                updated
            }
        }.await()
    }

    override suspend fun updateMatch(id: Long, change: MatchChange): SavedMatch {
        if (change is MatchChange.SetTournament) return assignTournament(id, change.name)
        val queued = localSync.pendingMatch(id)
        if (queued != null) {
            val current = queued.toSavedMatch()
            val updated = change.applyTo(current).copy(
                revision = current.revision + 1,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
            queuePending(updated)
            return updated
        }
        val ref = db.collection("matches").document(id.toString())
        try {
            return db.runTransaction { transaction ->
                val snapshot = transaction.get(ref)
                check(snapshot.exists()) { "Match is not available." }
                val current = decodeMatch(snapshot)
                val updated = change.applyTo(current)
                if (updated == current) current
                else updated.copy(revision = current.revision + 1, updatedAt = System.currentTimeMillis()).also {
                    transaction.set(ref, matchFields(it, it.revision, it.updatedAt), SetOptions.merge())
                }
            }.await()
        } catch (error: Exception) {
            if (error is CancellationException || !shouldQueueMatchWrite(error)) throw error
            val current = matches().first().firstOrNull { it.id == id }
                ?: throw IllegalStateException("Match is not available to save offline.", error)
            if (current.config.stage != MatchStage.LEAGUE) throw error
            val updated = change.applyTo(current).copy(
                revision = current.revision + 1,
                updatedAt = System.currentTimeMillis(),
                pendingSync = true
            )
            queuePending(updated)
            return updated
        }
    }

    private suspend fun queuePending(match: SavedMatch) {
        val queued = match.copy(pendingSync = true, updatedAt = maxOf(match.updatedAt, System.currentTimeMillis()))
        localSync.savePendingMatch(queued.toPendingMatch())
        schedulePendingMatchSync()
    }

    suspend fun syncPendingMatches(): Boolean {
        for (pending in localSync.pendingMatchesOnce()) {
            val ref = db.collection("matches").document(pending.id.toString())
            val latestUpdatedAt = db.runTransaction { transaction ->
                val current = transaction.get(ref)
                val match = pending.toSavedMatch()
                val tournamentId = current.getString("tournamentId") ?: match.config.tournamentId
                if (tournamentId.isNotEmpty()) {
                    val tournament = transaction.get(tournamentDocs.document(tournamentId))
                    if (tournament.getString("status") != "active") return@runTransaction pending.updatedAt
                } else if (match.config.tournament != "Unassigned" && !current.exists()) {
                    val id = tournamentKey(match.config.tournament)
                    val tournament = transaction.get(tournamentDocs.document(id))
                    if (tournament.exists()) return@runTransaction pending.updatedAt
                }
                val remoteUpdatedAt = current.getLong("updatedAt") ?: 0L
                if (current.exists() && remoteUpdatedAt > pending.updatedAt) {
                    remoteUpdatedAt
                } else {
                    val revision = if (current.exists()) (current.getLong("revision") ?: 0L) + 1 else 1L
                    val createdAt = current.getLong("createdAt") ?: pending.createdAt
                    val updated = match.copy(config = match.config.copy(tournamentId = tournamentId))
                    transaction.set(ref, matchFields(updated, revision, pending.updatedAt, createdAt), SetOptions.merge())
                    pending.updatedAt
                }
            }.await()
            if (latestUpdatedAt >= pending.updatedAt) {
                localSync.deletePendingMatch(pending)
            }
        }
        return localSync.pendingMatchesOnce().isNotEmpty()
    }

    private fun matchFields(match: SavedMatch, revision: Long, updatedAt: Long, createdAt: Long = match.createdAt) =
        mapOf(
            "title" to match.title,
            "config" to MatchJson.encode(match.config),
            "deliveries" to MatchJson.encode(match.deliveries),
            "createdAt" to createdAt,
            "revision" to revision,
            "updatedAt" to updatedAt
        ) + if (match.config.tournamentId.isEmpty()) emptyMap() else mapOf(
            "tournamentId" to match.config.tournamentId, "stage" to match.config.stage.name
        )

    private fun shouldQueueMatchWrite(error: Throwable): Boolean {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is com.google.firebase.firestore.FirebaseFirestoreException) {
                return cause.code in setOf(
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE,
                    com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED
                )
            }
            if (cause is java.io.IOException) return true
            cause = cause.cause
        }
        return false
    }

    private fun tournamentKey(name: String): String =
        MessageDigest.getInstance("SHA-256").digest(name.trim().lowercase(Locale.ROOT).toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun decodeMatch(doc: DocumentSnapshot) =
        SavedMatch(doc.id.toLong(), requireNotNull(doc.getString("title")),
            MatchJson.config(requireNotNull(doc.getString("config"))).copy(
                tournamentId = doc.getString("tournamentId").orEmpty(),
                stage = doc.getString("stage")?.let(MatchStage::valueOf) ?: MatchStage.LEAGUE),
            MatchJson.deliveries(requireNotNull(doc.getString("deliveries"))),
            requireNotNull(doc.getLong("createdAt")), requireNotNull(doc.getLong("revision")),
            doc.getLong("updatedAt") ?: 0L, videoId = doc.getString("videoId").orEmpty())

    override suspend fun savePlayer(player: PlayerProfile): Long {
        val id = if (player.id == 0L) newId() else player.id
        val ref = db.collection("players").document(id.toString())
        val existingPhoto = if (player.id == 0L) null else {
            val snapshot = ref.get(Source.SERVER).await()
            check(snapshot.exists()) { "Player is no longer available." }
            snapshot.getString("photoUrl").orEmpty()
        }
        writePlayer(id, existingPhoto, player.logoUri.takeIf { it.isNotBlank() && it != existingPhoto },
            mapOf("name" to player.name, "team" to player.team, "role" to player.role))
        return id
    }

    override suspend fun updatePlayerTeam(id: Long, expectedTeam: String, team: String) {
        val ref = db.collection("players").document(id.toString())
        db.runTransaction { tx ->
            val player = tx.get(ref)
            val oldRef = expectedTeam.takeIf { it.isNotBlank() }?.let { teamRef(it) }
            val targetRef = team.takeIf { it.isNotBlank() }?.let { teamRef(it) }
            val oldTeam = oldRef?.let { tx.get(it) }
            val target = targetRef?.let { if (it == oldRef) oldTeam else tx.get(it) }
            check(player.exists() && player.getString("team") == expectedTeam) {
                "The player or their team changed. Review the latest team and try again."
            }
            check(team.isBlank() || target?.exists() == true) { "Team no longer exists." }
            tx.update(ref, "team", team)
            if (oldTeam?.exists() == true) tx.update(oldRef, "revision", (oldTeam.getLong("revision") ?: 0L) + 1)
            if (target?.exists() == true && targetRef != oldRef)
                tx.update(targetRef, "revision", (target.getLong("revision") ?: 0L) + 1)
        }.await()
    }

    override suspend fun updatePlayerDetails(id: Long, name: String, role: String, logoUri: String?): String {
        val ref = db.collection("players").document(id.toString())
        val existing = ref.get(Source.SERVER).await()
        check(existing.exists()) { "Player is no longer available." }
        val currentPhoto = existing.getString("photoUrl").orEmpty()
        return writePlayer(id, currentPhoto, logoUri?.takeUnless { it == currentPhoto }, mapOf("name" to name, "role" to role))
    }

    private suspend fun writePlayer(id: Long, previousPhoto: String?, photoChange: String?,
                                    details: Map<String, String>): String {
        val ref = db.collection("players").document(id.toString())
        val upload = photoChange?.takeIf { it.isNotBlank() }?.let {
            FirebaseStorage.getInstance().reference.child("player-logos/$id/${UUID.randomUUID()}.jpg")
        }
        val bytes = if (upload != null) withContext(Dispatchers.IO) {
            PlayerPhoto.jpeg(context, Uri.parse(checkNotNull(photoChange)))
        } else null
        val savedPhoto = try {
            val url = if (upload != null && bytes != null) {
                upload.putBytes(bytes, StorageMetadata.Builder().setContentType("image/jpeg").build()).await()
                upload.downloadUrl.await().toString()
            } else photoChange ?: previousPhoto.orEmpty()
            db.runTransaction { tx ->
                val current = tx.get(ref)
                check(if (previousPhoto == null) !current.exists() else
                    current.exists() && current.getString("photoUrl").orEmpty() == previousPhoto) {
                    "Player changed. Review it and try again."
                }
                val fields = details + ("photoUrl" to url)
                if (previousPhoto == null) tx.set(ref, fields) else tx.update(ref, fields)
            }.await()
            url
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (upload != null) {
                try {
                    upload.delete().await()
                } catch (cleanupError: Exception) {
                    error.addSuppressed(cleanupError)
                }
            }
            throw error
        }
        if (!previousPhoto.isNullOrBlank() && previousPhoto != savedPhoto) {
            try {
                deleteStoredLogo(previousPhoto)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                android.util.Log.w("CloudScoreRepository", "Could not remove the previous player photo.", error)
            }
        }
        return savedPhoto
    }

    override suspend fun deletePlayer(id: Long) {
        val ref = db.collection("players").document(id.toString())
        val photoUrl = ref.get(Source.SERVER).await().getString("photoUrl").orEmpty()
        db.runTransaction { tx ->
            check(tx.get(ref).exists()) { "Player no longer exists." }
            tx.delete(ref)
        }.await()
        if (photoUrl.isNotBlank()) {
            try {
                deleteStoredLogo(photoUrl)
            } catch (error: Exception) {
                throw IllegalStateException("Player was deleted, but their photo could not be removed from Firebase Storage.", error)
            }
        }
    }
}
