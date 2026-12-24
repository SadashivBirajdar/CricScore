package com.sadashiv.cricscore

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sadashiv.cricscore.data.RoomScoreRepository
import com.sadashiv.cricscore.data.PendingMatchEntity
import com.sadashiv.cricscore.data.ScoreDatabase
import com.sadashiv.cricscore.data.toPendingMatch
import com.sadashiv.cricscore.data.toSavedMatch
import com.sadashiv.cricscore.domain.PlayerProfile
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class RoomScoreRepositoryTest {
    @Test fun playerPhotoIsResizedReplacedAndRemoved() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "score-photo-${UUID.randomUUID()}.db"
        val database = ScoreDatabase.build(context, name)
        val source = File.createTempFile("player-photo-", ".png", context.cacheDir)
        var id: Long? = null
        val repository = RoomScoreRepository(database.scores(), context)
        try {
            val bitmap = Bitmap.createBitmap(1600, 800, Bitmap.Config.ARGB_8888)
            try {
                source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally {
                bitmap.recycle()
            }
            val input = Uri.fromFile(source).toString()
            val playerId = repository.savePlayer(PlayerProfile(name = "Photo test", team = "", role = "", logoUri = input))
            id = playerId
            val original = repository.players().first().single { it.id == playerId }.logoUri
            val originalFile = File(checkNotNull(Uri.parse(original).path))
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(originalFile.path, bounds)
            assertEquals("image/jpeg", bounds.outMimeType)
            assertEquals(1024, bounds.outWidth)
            assertEquals(512, bounds.outHeight)

            val replacement = repository.updatePlayerDetails(playerId, "Photo test", "", input)
            assertNotEquals(original, replacement)
            assertEquals(replacement, repository.players().first().single { it.id == playerId }.logoUri)
            assertFalse(originalFile.exists())
            assertEquals(replacement, repository.updatePlayerDetails(playerId, "Renamed", "", null))
            assertEquals("", repository.updatePlayerDetails(playerId, "Renamed", "", ""))
            assertEquals("", repository.players().first().single { it.id == playerId }.logoUri)
            assertFalse(File(checkNotNull(Uri.parse(replacement).path)).exists())
        } finally {
            id?.let { repository.deletePlayer(it) }
            source.delete()
            database.close()
            context.deleteDatabase(name)
        }
    }

    private val expectedTeams = mapOf(
        "PRESIDENTIAL LIONS" to setOf("Hrishikesh Damle", "Lav Patidar", "Kaustubh Kotkar", "Naren Thakur", "Sanket T", "Pravin W", "Manish Surve", "CK"),
        "PRESIDENTIAL KINGSMEN" to setOf("Shamkant Patil", "Anand Gudadhe", "Rakesh Patil", "Pritesh Sortee", "Somnath Pansare", "Deepak Chandanshive", "Kaustubh Patil", "Pravin Rathod"),
        "PRESIDENTIAL ROYALS" to setOf("Aniket Survase", "Dhruv Patil", "Shree Ganesh", "Saurabh", "Vaibhav Belote", "Yogesh Mahure", "Ruhaan Sharma", "Nilesh"),
        "PRESIDENTIAL PHOENIX" to setOf("Diyen Mishra", "Mayuresh Barve", "Arush Mishra", "Swapnil Padwal", "Dipak Chinchole", "Hridhaan", "Mayur Naik", "Akash"),
        "PRESIDENTIAL KNIGHTS" to setOf("Meghsham Jadhav", "Prasad Sapkal", "Sameer Ambekar", "VISHWAJIT PATIL", "Durvesh Bendale", "Om Sane", "Sandesh Gharal", "Ojas"),
        "PRESIDENTIAL MAVERICKS" to setOf("Mangesh Bhosale", "Vijay Kumbhar", "Bhushan Kale", "Vishal Kharat", "Babasaheb Yawalkar", "Ayush", "Anand A", "Sadashiv"),
        "PRESIDENTIAL WARRIOR" to setOf("Mahipal Danej", "Rohit Sharma", "Ashish Patil", "Amey Adannavar", "Mahesh awari", "Sangram Barge", "Amar", "Sachin")
    )

    @Test fun resettingDefaultsRestoresAssignmentsAndMissingDataWithoutChangingHistory() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "score-reset-${UUID.randomUUID()}.db"
        val database = ScoreDatabase.build(context, name)
        try {
            val repo = RoomScoreRepository(database.scores())
            val initial = repo.players().first()
            val moved = initial.first { it.name == "Sadashiv" }
            assertTrue(repo.createTeam("Custom team"))
            repo.updatePlayerTeam(moved.id, moved.team, "Custom team")
            repo.updatePlayerDetails(moved.id, moved.name, "Captain", null)
            val custom = repo.savePlayer(PlayerProfile(name = "Custom player", team = "Custom team", role = "Bowler"))
            repo.deletePlayer(initial.first { it.name == "CK" }.id)
            repo.deleteTeam("PRESIDENTIAL LIONS")
            val match = com.sadashiv.cricscore.domain.SavedMatch(title = "Historical match",
                config = com.sadashiv.cricscore.domain.MatchConfig("Custom team", "Other",
                    listOf("A", "B"), listOf("C", "D"), 1, emptySet()))
            repo.saveMatch(match)
            val history = repo.matches().first()

            repo.restoreDefaultTeams()
            val restored = repo.players().first()
            assertEquals(57, restored.size)
            assertEquals(expectedTeams, restored.filterNot { it.id == custom }.groupBy { it.team }
                .mapValues { (_, players) -> players.map { it.name }.toSet() })
            assertEquals("Captain", restored.single { it.id == moved.id }.role)
            assertEquals("Custom team", restored.single { it.id == custom }.team)
            assertEquals(expectedTeams.keys + "Custom team", repo.teams().first().toSet())
            assertEquals(history, repo.matches().first())

            repo.restoreDefaultTeams()
            assertEquals(restored, repo.players().first())
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun defaultsAreCreatedOnceAndEditsAndDeletionsPersist() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "score-test-${UUID.randomUUID()}.db"
        var database = ScoreDatabase.build(context, name)
        try {
            val repository = RoomScoreRepository(database.scores())
            val players = repository.players().first()
            assertEquals(56, players.size)
            assertEquals(expectedTeams.keys, repository.teams().first().toSet())
            assertTrue(repository.createTeam("Empty team"))
            assertFalse(repository.createTeam("empty TEAM"))
            assertEquals(expectedTeams, players.groupBy { it.team }.mapValues { (_, profiles) -> profiles.map { it.name }.toSet() })
            assertTrue(players.all { it.role.isEmpty() })
            repository.deletePlayer(players.first { it.name == "Om Sane" }.id)
            val ck = players.first { it.name == "CK" }
            repository.savePlayer(ck.copy(role = "Captain"))
            database.close()
            database = ScoreDatabase.build(context, name)
            val reopened = RoomScoreRepository(database.scores()).players().first()
            assertEquals(55, reopened.size)
            assertTrue(RoomScoreRepository(database.scores()).teams().first().contains("Empty team"))
            assertFalse(reopened.any { it.name == "Om Sane" })
            assertEquals(PlayerProfile(ck.id, "CK", "PRESIDENTIAL LIONS", "Captain"), reopened.first { it.id == ck.id })
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun queuedMatchSnapshotsCoalesceAndSurviveDatabaseReopen() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "score-test-${UUID.randomUUID()}.db"
        var database = ScoreDatabase.build(context, name)
        val config = com.sadashiv.cricscore.domain.MatchConfig(
            "A", "B", listOf("A1", "A2"), listOf("B1", "B2"), 2, emptySet())
        try {
            val dao = database.scores()
            val first = com.sadashiv.cricscore.domain.SavedMatch(
                id = 42, title = "A vs B", config = config, updatedAt = 100)
                .toPendingMatch()
            dao.savePendingMatch(first)
            val latest = com.sadashiv.cricscore.domain.SavedMatch(
                id = 42, title = "A vs B", config = config,
                deliveries = listOf(com.sadashiv.cricscore.domain.Delivery(
                    0, 1, com.sadashiv.cricscore.domain.Extra.NONE,
                    com.sadashiv.cricscore.domain.Dismissal.NONE, "", "B1")),
                revision = 2, updatedAt = 200
            ).toPendingMatch()
            dao.savePendingMatch(latest)
            assertEquals(latest, dao.pendingMatchesOnce().single())

            database.close()
            database = ScoreDatabase.build(context, name)
            val restored = database.scores().pendingMatchesOnce().single().toSavedMatch()
            assertEquals(2, restored.revision)
            assertEquals(200, restored.updatedAt)
            assertTrue(restored.pendingSync)
            assertEquals("A vs B", restored.title)
            assertEquals(1, restored.deliveries.single().runs)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun deletingTeamPreservesPlayersAndMatches() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "score-test-${UUID.randomUUID()}.db"
        val database = ScoreDatabase.build(context, name)
        try {
            val repo = RoomScoreRepository(database.scores())
            val before = repo.players().first()
            val team = "PRESIDENTIAL LIONS"
            val affected = before.filter { it.team == team }
            val match = com.sadashiv.cricscore.domain.SavedMatch(title = "Match",
                config = com.sadashiv.cricscore.domain.MatchConfig("A", "B",
                    listOf("A1", "A2"), listOf("B1", "B2"), 1, emptySet()))
            repo.saveMatch(match)
            repo.deleteTeam(team)
            val after = repo.players().first()
            assertEquals(before.size, after.size)
            affected.forEach { player -> assertEquals(player.copy(team = ""), after.first { it.id == player.id }) }
            assertFalse(repo.teams().first().contains(team))
            assertEquals("Match", repo.matches().first().single().title)
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun renamingTeamUpdatesPlayersAndRejectsDuplicateAtomically() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "score-test-${UUID.randomUUID()}.db"
        val database = ScoreDatabase.build(context, name)
        try {
            val repo = RoomScoreRepository(database.scores())
            val members = repo.players().first().filter { it.team == "PRESIDENTIAL LIONS" }
            try {
                repo.renameTeam("PRESIDENTIAL LIONS", "PRESIDENTIAL ROYALS")
                fail("Expected duplicate team to be rejected")
            } catch (expected: IllegalStateException) {
                assertEquals("This team already exists.", expected.message)
            }
            assertTrue(repo.teams().first().contains("PRESIDENTIAL LIONS"))
            repo.renameTeam("PRESIDENTIAL LIONS", "Lions")
            assertFalse(repo.teams().first().contains("PRESIDENTIAL LIONS"))
            assertTrue(repo.teams().first().contains("Lions"))
            members.forEach { player ->
                assertEquals(player.copy(team = "Lions"), repo.players().first().first { it.id == player.id })
            }
            repo.renameTeam("Lions", "LIONS")
            assertTrue(repo.teams().first().contains("LIONS"))
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
