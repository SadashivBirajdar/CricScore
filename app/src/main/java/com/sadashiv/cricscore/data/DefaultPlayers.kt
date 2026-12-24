package com.sadashiv.cricscore.data

import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sadashiv.cricscore.domain.PlayerProfile
import java.util.Locale

internal object DefaultPlayers {
    private val teams = linkedMapOf(
        "PRESIDENTIAL LIONS" to listOf(
            "Hrishikesh Damle", "Lav Patidar", "Kaustubh Kotkar", "Naren Thakur",
            "Sanket T", "Pravin W", "Manish Surve"
        ),
        "PRESIDENTIAL KINGSMEN" to listOf(
            "Shamkant Patil", "Anand Gudadhe", "Rakesh Patil", "Pritesh Sortee",
            "Somnath Pansare", "Deepak Chandanshive", "Kaustubh Patil"
        ),
        "PRESIDENTIAL ROYALS" to listOf(
            "Aniket Survase", "Dhruv Patil", "Shree Ganesh", "Saurabh",
            "Vaibhav Belote", "Yogesh Mahure", "Ruhaan Sharma"
        ),
        "PRESIDENTIAL PHOENIX" to listOf(
            "Diyen Mishra", "Mayuresh Barve", "Arush Mishra", "Swapnil Padwal",
            "Dipak Chinchole", "Hridhaan", "Mayur Naik"
        ),
        "PRESIDENTIAL KNIGHTS" to listOf(
            "Meghsham Jadhav", "Prasad Sapkal", "Sameer Ambekar", "VISHWAJIT PATIL",
            "Durvesh Bendale", "Om Sane", "Sandesh Gharal"
        ),
        "PRESIDENTIAL MAVERICKS" to listOf(
            "Mangesh Bhosale", "Vijay Kumbhar", "Bhushan Kale", "Vishal Kharat",
            "Babasaheb Yawalkar", "Ayush", "Anand A"
        ),
        "PRESIDENTIAL WARRIOR" to listOf(
            "Mahipal Danej", "Rohit Sharma", "Ashish Patil", "Amey Adannavar",
            "Mahesh awari", "Sangram Barge", "Amar"
        )
    )

    private val additionalPlayers = mapOf(
        "PRESIDENTIAL LIONS" to "CK",
        "PRESIDENTIAL KINGSMEN" to "Pravin Rathod",
        "PRESIDENTIAL PHOENIX" to "Akash",
        "PRESIDENTIAL ROYALS" to "Nilesh",
        "PRESIDENTIAL KNIGHTS" to "Ojas",
        "PRESIDENTIAL WARRIOR" to "Sachin",
        "PRESIDENTIAL MAVERICKS" to "Sadashiv"
    )

    val rosters: Map<String, List<String>> = teams.mapValues { (team, names) ->
        names + listOfNotNull(additionalPlayers[team])
    }

    fun restoration(players: List<PlayerProfile>): List<PlayerProfile> {
        val byName = players.groupBy { it.name.trim().lowercase(Locale.ROOT) }
        return rosters.flatMap { (team, names) ->
            names.map { name ->
                val existing = byName[name.lowercase(Locale.ROOT)].orEmpty()
                check(existing.size <= 1) {
                    "More than one player is named $name. Resolve the duplicate profiles before resetting default teams."
                }
                existing.singleOrNull()?.copy(team = team)
                    ?: PlayerProfile(name = name, team = team, role = "")
            }
        }
    }

    val onCreate = object : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) = seed(db)
    }

    private fun seed(db: SupportSQLiteDatabase) {
        teams.forEach { (team, names) ->
            db.execSQL("INSERT INTO teams (`key`, name) VALUES (?, ?)",
                arrayOf(team.lowercase(java.util.Locale.ROOT), team))
            names.forEach { name ->
                db.execSQL("INSERT INTO players (name, team, role) VALUES (?, ?, '')", arrayOf(name, team))
            }
        }
        additionalPlayers.forEach { (team, name) ->
            db.execSQL("INSERT INTO players (name, team, role) VALUES (?, ?, '')", arrayOf(name, team))
        }
    }
}
