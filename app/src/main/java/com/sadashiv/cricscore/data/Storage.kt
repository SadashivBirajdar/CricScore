package com.sadashiv.cricscore.data

import android.content.Context
import android.net.Uri
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ColumnInfo
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sadashiv.cricscore.domain.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

@Entity(tableName = "matches")
data class MatchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val config: String,
    val deliveries: String = "[]",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "players")
data class PlayerEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val team: String,
    val role: String,
    @ColumnInfo(defaultValue = "''") val logoUri: String = ""
)

@Entity(tableName = "teams")
data class TeamEntity(
    @PrimaryKey val key: String,
    val name: String,
    @ColumnInfo(defaultValue = "''") val logoUri: String = ""
)

@Entity(tableName = "pending_cloud_matches")
data class PendingMatchEntity(
    @PrimaryKey val id: Long,
    val title: String,
    val config: String,
    val deliveries: String,
    val createdAt: Long,
    val revision: Long,
    val updatedAt: Long
)

@Dao
interface ScoreDao {
    @Query("SELECT * FROM matches ORDER BY createdAt DESC, id DESC")
    fun matches(): Flow<List<MatchEntity>>

    @Query("SELECT * FROM players ORDER BY name COLLATE NOCASE")
    fun players(): Flow<List<PlayerEntity>>

    @Query("SELECT * FROM players WHERE id = :id")
    suspend fun player(id: Long): PlayerEntity?

    @Query("SELECT * FROM teams ORDER BY name COLLATE NOCASE")
    fun teams(): Flow<List<TeamEntity>>

    @Query("SELECT * FROM teams ORDER BY name COLLATE NOCASE")
    fun teamsWithLogos(): Flow<List<TeamEntity>>

    @Query("SELECT * FROM teams WHERE `key` = :key")
    suspend fun team(key: String): TeamEntity?

    @Query("UPDATE teams SET logoUri = :logoUri WHERE `key` = :key")
    suspend fun updateTeamLogo(key: String, logoUri: String): Int

    @Query("SELECT * FROM pending_cloud_matches ORDER BY updatedAt")
    fun pendingMatches(): Flow<List<PendingMatchEntity>>

    @Query("SELECT * FROM pending_cloud_matches ORDER BY updatedAt")
    suspend fun pendingMatchesOnce(): List<PendingMatchEntity>

    @Query("SELECT * FROM pending_cloud_matches WHERE id = :id")
    suspend fun pendingMatch(id: Long): PendingMatchEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePendingMatch(match: PendingMatchEntity)

    @Query("DELETE FROM pending_cloud_matches WHERE id = :id AND revision = :revision AND updatedAt = :updatedAt")
    suspend fun deletePendingMatch(id: Long, revision: Long, updatedAt: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun createTeam(team: TeamEntity): Long

    @Query("DELETE FROM teams WHERE `key` = :key")
    suspend fun deleteTeamByKey(key: String): Int

    @Query("UPDATE players SET team = '' WHERE TRIM(team) = :name COLLATE NOCASE")
    suspend fun clearTeamPlayers(name: String)

    @Query("UPDATE players SET team = :newName WHERE TRIM(team) = :oldName COLLATE NOCASE")
    suspend fun renameTeamPlayers(oldName: String, newName: String)

    @Query("UPDATE teams SET name = :name WHERE `key` = :key")
    suspend fun updateTeamName(key: String, name: String): Int

    @Transaction
    suspend fun renameTeam(oldKey: String, oldName: String, newKey: String, newName: String) {
        val existing = checkNotNull(team(oldKey)) { "Team no longer exists." }
        if (oldKey == newKey) {
            check(updateTeamName(oldKey, newName) == 1) { "Team no longer exists." }
        } else {
            check(deleteTeamByKey(oldKey) == 1) { "Team no longer exists." }
            check(createTeam(existing.copy(key = newKey, name = newName)) != -1L) { "This team already exists." }
        }
        renameTeamPlayers(oldName, newName)
    }

    @Transaction
    suspend fun deleteTeam(key: String, name: String) {
        check(deleteTeamByKey(key) == 1) { "Team no longer exists." }
        clearTeamPlayers(name)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveMatch(match: MatchEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePlayer(player: PlayerEntity): Long

    @Query("DELETE FROM players WHERE id = :id")
    suspend fun deletePlayer(id: Long)

    @Query("UPDATE players SET team = :team WHERE id = :id AND team = :expectedTeam")
    suspend fun updatePlayerTeam(id: Long, expectedTeam: String, team: String): Int

    @Query("UPDATE players SET name = :name, role = :role, logoUri = :logoUri WHERE id = :id")
    suspend fun updatePlayerDetails(id: Long, name: String, role: String, logoUri: String): Int
}

@Database(entities = [MatchEntity::class, PlayerEntity::class, TeamEntity::class, PendingMatchEntity::class],
    version = 9, exportSchema = false)
abstract class ScoreDatabase : RoomDatabase() {
    abstract fun scores(): ScoreDao

    companion object {
        @Volatile private var instance: ScoreDatabase? = null
        private val migrations = ((1..5).map { oldVersion ->
            object : Migration(oldVersion, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `teams` (`key` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`key`))")
                    db.execSQL("""INSERT OR IGNORE INTO teams (`key`, name)
                        SELECT LOWER(TRIM(team)), TRIM(team) FROM players WHERE TRIM(team) != ''""")
                }
            }
        } + object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `pending_cloud_matches` (
                    `id` INTEGER NOT NULL,
                    `title` TEXT NOT NULL,
                    `config` TEXT NOT NULL,
                    `deliveries` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `revision` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`id`))""")
            }
        } + object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `teams` ADD COLUMN `logoUri` TEXT NOT NULL DEFAULT ''")
            }
        } + object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `players` ADD COLUMN `logoUri` TEXT NOT NULL DEFAULT ''")
            }
        }).toTypedArray()
        fun build(context: Context, name: String): ScoreDatabase =
            Room.databaseBuilder(context.applicationContext, ScoreDatabase::class.java, name)
                .addMigrations(*migrations)
                .addCallback(DefaultPlayers.onCreate)
                .build()

        fun get(context: Context): ScoreDatabase = instance ?: synchronized(this) {
            instance ?: build(context, "cricscore.db").also { instance = it }
        }
    }
}

internal object MatchJson {
    fun encode(config: MatchConfig): String = JSONObject()
        .put("team1", config.team1).put("team2", config.team2)
        .put("players1", JSONArray(config.players1)).put("players2", JSONArray(config.players2))
        .put("overs", config.overs).put("powerOvers", JSONArray(config.powerOvers.sorted()))
        .put("tournament", config.tournament).put("manualSelection", config.manualSelection).toString()

    fun config(value: String): MatchConfig {
        val json = JSONObject(value)
        return MatchConfig(json.getString("team1"), json.getString("team2"),
            strings(json.getJSONArray("players1")), strings(json.getJSONArray("players2")),
            json.getInt("overs"), (0 until json.getJSONArray("powerOvers").length())
                .map { json.getJSONArray("powerOvers").getInt(it) }.toSet(),
            json.optString("tournament", "Unassigned").trim().ifEmpty { "Unassigned" },
            json.optBoolean("manualSelection", false))
    }

    fun encode(deliveries: List<Delivery>): String = JSONArray().apply {
        deliveries.forEach { ball ->
            put(JSONObject().put("innings", ball.innings).put("runs", ball.runs)
                .put("extra", ball.extra.name).put("dismissal", ball.dismissal.name)
                .put("dismissed", ball.dismissed).put("bowler", ball.bowler)
                .put("striker", ball.striker).put("nonStriker", ball.nonStriker)
                .put("powerOver", ball.powerOver))
        }
    }.toString()

    fun deliveries(value: String): List<Delivery> {
        val array = JSONArray(value)
        return (0 until array.length()).map {
            val ball = array.getJSONObject(it)
            Delivery(ball.getInt("innings"), ball.getInt("runs"), Extra.valueOf(ball.getString("extra")),
                Dismissal.valueOf(ball.getString("dismissal")), ball.getString("dismissed"), ball.getString("bowler"),
                ball.optString("striker", ""), ball.optString("nonStriker", ""),
                if (ball.has("powerOver") && !ball.isNull("powerOver")) ball.getBoolean("powerOver") else null)
        }
    }

    private fun strings(array: JSONArray) = (0 until array.length()).map { array.getString(it) }
}

fun PendingMatchEntity.toSavedMatch() = SavedMatch(
    id = id,
    title = title,
    config = MatchJson.config(config),
    deliveries = MatchJson.deliveries(deliveries),
    createdAt = createdAt,
    revision = revision,
    updatedAt = updatedAt,
    pendingSync = true
)

fun SavedMatch.toPendingMatch(updatedAt: Long = this.updatedAt) = PendingMatchEntity(
    id = id,
    title = title,
    config = MatchJson.encode(config),
    deliveries = MatchJson.encode(deliveries),
    createdAt = createdAt,
    revision = revision,
    updatedAt = updatedAt
)

class RoomScoreRepository(private val dao: ScoreDao, private val context: Context? = null) : ScoreRepository {
    internal fun pendingMatches(): Flow<List<PendingMatchEntity>> = dao.pendingMatches()
    internal suspend fun pendingMatchesOnce(): List<PendingMatchEntity> = dao.pendingMatchesOnce()
    internal suspend fun pendingMatch(id: Long): PendingMatchEntity? = dao.pendingMatch(id)
    internal suspend fun savePendingMatch(match: PendingMatchEntity) = dao.savePendingMatch(match)
    internal suspend fun deletePendingMatch(match: PendingMatchEntity) {
        dao.deletePendingMatch(match.id, match.revision, match.updatedAt)
    }

    override fun teams(): Flow<List<String>> = dao.teams().map { teams -> teams.map { it.name } }
    override suspend fun createTeam(name: String): Boolean =
        dao.createTeam(TeamEntity(name.trim().lowercase(java.util.Locale.ROOT), name.trim())) != -1L
    override fun teamLogos(): Flow<Map<String, String>> = dao.teamsWithLogos().map { teams ->
        teams.mapNotNull { team ->
            team.logoUri.takeIf(String::isNotBlank)?.let { path ->
                team.name to Uri.fromFile(File(path)).toString()
            }
        }.toMap()
    }

    override suspend fun saveTeamLogo(team: String, uri: String) {
        val key = team.trim().lowercase(java.util.Locale.ROOT)
        val existing = checkNotNull(dao.team(key)) { "Team no longer exists." }
        if (uri.isBlank()) {
            check(dao.updateTeamLogo(key, "") == 1) { "Team no longer exists." }
            File(existing.logoUri).takeIf { it.isFile }?.delete()
            return
        }
        val appContext = checkNotNull(context) { "Local logo storage is unavailable." }.applicationContext
        val directory = File(appContext.filesDir, "team-logos")
        check(directory.exists() || directory.mkdirs()) { "Could not create team logo storage." }
        val fileId = UUID.randomUUID().toString()
        val destination = File(directory, "${sha256(key)}-$fileId.image")
        val temporary = File(directory, "$fileId.tmp")
        try {
            val input = appContext.contentResolver.openInputStream(Uri.parse(uri))
                ?: error("Could not read the selected image.")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= MAX_TEAM_LOGO_BYTES) { "Team logos must be smaller than 5 MB." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(temporary.renameTo(destination)) { "Could not save the selected team logo." }
            check(dao.updateTeamLogo(key, destination.absolutePath) == 1) { "Team no longer exists." }
            File(existing.logoUri).takeIf { it.isFile && it != destination }?.delete()
        } catch (error: Exception) {
            temporary.delete()
            destination.delete()
            throw error
        }
    }

    override suspend fun renameTeam(oldName: String, newName: String) =
        dao.renameTeam(oldName.trim().lowercase(java.util.Locale.ROOT), oldName.trim(),
            newName.trim().lowercase(java.util.Locale.ROOT), newName.trim())
    override suspend fun deleteTeam(name: String) {
        val key = name.trim().lowercase(java.util.Locale.ROOT)
        val logoUri = dao.team(key)?.logoUri.orEmpty()
        dao.deleteTeam(key, name.trim())
        File(logoUri).takeIf { it.isFile }?.delete()
    }
    override fun matches(): Flow<List<SavedMatch>> = dao.matches().map { matches ->
        matches.map {
            SavedMatch(it.id, it.title, MatchJson.config(it.config), MatchJson.deliveries(it.deliveries), it.createdAt)
        }
    }

    override fun players(): Flow<List<PlayerProfile>> = dao.players().map { players ->
        players.map { player ->
            PlayerProfile(player.id, player.name, player.team, player.role,
                player.logoUri.takeIf(String::isNotBlank)?.let { Uri.fromFile(File(it)).toString() }.orEmpty())
        }
    }

    override suspend fun saveMatch(match: SavedMatch): Long = dao.saveMatch(
        MatchEntity(match.id, match.title, MatchJson.encode(match.config), MatchJson.encode(match.deliveries), match.createdAt)
    )

    override suspend fun savePlayer(player: PlayerProfile): Long {
        val existing = player.id.takeIf { it != 0L }?.let { dao.player(it) }
        val savedId = dao.savePlayer(PlayerEntity(player.id, player.name, player.team, player.role,
            existing?.logoUri.orEmpty()))
        if (player.logoUri.isNotBlank() &&
            player.logoUri != existing?.logoUri?.let { Uri.fromFile(File(it)).toString() }) {
            savePlayerLogo(savedId, player.logoUri)
        }
        return savedId
    }

    override suspend fun updatePlayerTeam(id: Long, expectedTeam: String, team: String) {
        check(dao.updatePlayerTeam(id, expectedTeam, team) == 1) {
            "The player or their team changed. Review the latest team and try again."
        }
    }

    override suspend fun updatePlayerDetails(id: Long, name: String, role: String, logoUri: String?) {
        val current = checkNotNull(dao.player(id)) { "Player is no longer available." }
        val photo = logoUri ?: current.logoUri.takeIf(String::isNotBlank)
            ?.let { Uri.fromFile(File(it)).toString() }.orEmpty()
        if (photo.isNotBlank() && photo != Uri.fromFile(File(current.logoUri)).toString()) {
            val newPath = copyPlayerLogo(id, photo)
            check(dao.updatePlayerDetails(id, name, role, newPath) == 1) { "Player is no longer available." }
            File(current.logoUri).takeIf { it.isFile }?.delete()
        } else {
            val newPath = if (photo.isBlank()) "" else current.logoUri
            check(dao.updatePlayerDetails(id, name, role, newPath) == 1) { "Player is no longer available." }
            if (photo.isBlank()) File(current.logoUri).takeIf { it.isFile }?.delete()
        }
    }

    private suspend fun savePlayerLogo(id: Long, uri: String) {
        val current = checkNotNull(dao.player(id)) { "Player is no longer available." }
        if (uri.isBlank()) return
        val newPath = copyPlayerLogo(id, uri)
        check(dao.updatePlayerDetails(id, current.name, current.role, newPath) == 1) {
            "Player is no longer available."
        }
        File(current.logoUri).takeIf { it.isFile }?.delete()
    }

    private fun copyPlayerLogo(id: Long, uri: String): String {
        val appContext = checkNotNull(context) { "Local player photo storage is unavailable." }.applicationContext
        val directory = File(appContext.filesDir, "player-logos")
        check(directory.exists() || directory.mkdirs()) { "Could not create player photo storage." }
        val fileId = UUID.randomUUID().toString()
        val destination = File(directory, "$id-$fileId.image")
        val temporary = File(directory, "$fileId.tmp")
        try {
            val input = appContext.contentResolver.openInputStream(Uri.parse(uri))
                ?: error("Could not read the selected player photo.")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= MAX_TEAM_LOGO_BYTES) { "Player photos must be smaller than 5 MB." }
                        output.write(buffer, 0, count)
                    }
                }
            }
            check(temporary.renameTo(destination)) { "Could not save the selected player photo." }
            return destination.absolutePath
        } catch (error: Exception) {
            temporary.delete()
            destination.delete()
            throw error
        }
    }

    override suspend fun deletePlayer(id: Long) {
        val logoUri = dao.player(id)?.logoUri.orEmpty()
        dao.deletePlayer(id)
        File(logoUri).takeIf { it.isFile }?.delete()
    }

    private fun sha256(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private companion object {
        const val MAX_TEAM_LOGO_BYTES = 5L * 1024 * 1024
    }
}
