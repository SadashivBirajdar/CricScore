package com.sadashiv.cricscore.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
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
    val role: String
)

@Entity(tableName = "teams")
data class TeamEntity(@PrimaryKey val key: String, val name: String)

@Dao
interface ScoreDao {
    @Query("SELECT * FROM matches ORDER BY createdAt DESC, id DESC")
    fun matches(): Flow<List<MatchEntity>>

    @Query("SELECT * FROM players ORDER BY name COLLATE NOCASE")
    fun players(): Flow<List<PlayerEntity>>

    @Query("SELECT * FROM teams ORDER BY name COLLATE NOCASE")
    fun teams(): Flow<List<TeamEntity>>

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
        if (oldKey == newKey) {
            check(updateTeamName(oldKey, newName) == 1) { "Team no longer exists." }
        } else {
            check(deleteTeamByKey(oldKey) == 1) { "Team no longer exists." }
            check(createTeam(TeamEntity(newKey, newName)) != -1L) { "This team already exists." }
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

    @Query("UPDATE players SET name = :name, role = :role WHERE id = :id")
    suspend fun updatePlayerDetails(id: Long, name: String, role: String): Int
}

@Database(entities = [MatchEntity::class, PlayerEntity::class, TeamEntity::class], version = 6, exportSchema = false)
abstract class ScoreDatabase : RoomDatabase() {
    abstract fun scores(): ScoreDao

    companion object {
        @Volatile private var instance: ScoreDatabase? = null
        private val migrations = (1..5).map { oldVersion ->
            object : Migration(oldVersion, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TABLE IF NOT EXISTS `teams` (`key` TEXT NOT NULL, `name` TEXT NOT NULL, PRIMARY KEY(`key`))")
                    db.execSQL("""INSERT OR IGNORE INTO teams (`key`, name)
                        SELECT LOWER(TRIM(team)), TRIM(team) FROM players WHERE TRIM(team) != ''""")
                }
            }
        }.toTypedArray()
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

class RoomScoreRepository(private val dao: ScoreDao) : ScoreRepository {
    override fun teams(): Flow<List<String>> = dao.teams().map { teams -> teams.map { it.name } }
    override suspend fun createTeam(name: String): Boolean =
        dao.createTeam(TeamEntity(name.trim().lowercase(java.util.Locale.ROOT), name.trim())) != -1L
    override suspend fun renameTeam(oldName: String, newName: String) =
        dao.renameTeam(oldName.trim().lowercase(java.util.Locale.ROOT), oldName.trim(),
            newName.trim().lowercase(java.util.Locale.ROOT), newName.trim())
    override suspend fun deleteTeam(name: String) =
        dao.deleteTeam(name.trim().lowercase(java.util.Locale.ROOT), name.trim())
    override fun matches(): Flow<List<SavedMatch>> = dao.matches().map { matches ->
        matches.map {
            SavedMatch(it.id, it.title, MatchJson.config(it.config), MatchJson.deliveries(it.deliveries), it.createdAt)
        }
    }

    override fun players(): Flow<List<PlayerProfile>> = dao.players().map { players ->
        players.map { PlayerProfile(it.id, it.name, it.team, it.role) }
    }

    override suspend fun saveMatch(match: SavedMatch): Long = dao.saveMatch(
        MatchEntity(match.id, match.title, MatchJson.encode(match.config), MatchJson.encode(match.deliveries), match.createdAt)
    )

    override suspend fun savePlayer(player: PlayerProfile): Long =
        dao.savePlayer(PlayerEntity(player.id, player.name, player.team, player.role))

    override suspend fun updatePlayerTeam(id: Long, expectedTeam: String, team: String) {
        check(dao.updatePlayerTeam(id, expectedTeam, team) == 1) {
            "The player or their team changed. Review the latest team and try again."
        }
    }

    override suspend fun updatePlayerDetails(id: Long, name: String, role: String) {
        check(dao.updatePlayerDetails(id, name, role) == 1) { "Player is no longer available." }
    }

    override suspend fun deletePlayer(id: Long) = dao.deletePlayer(id)
}
