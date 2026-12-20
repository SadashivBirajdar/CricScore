package com.sadashiv.cricscore.domain

enum class MatchStage(val label: String) {
    LEAGUE("League"), SEMI_1("Semifinal 1"), SEMI_2("Semifinal 2"), FINAL("Final")
}

data class Tournament(
    val id: String,
    val name: String,
    val deleting: Boolean = false,
    val deleted: Boolean = false,
    val seeds: List<String> = emptyList(),
    val slots: Map<MatchStage, Long> = emptyMap()
) {
    fun bracket(matches: List<SavedMatch>): List<PlayoffFixture> {
        if (seeds.size != 4) return emptyList()
        fun fixture(stage: MatchStage, first: String?, second: String?) =
            PlayoffFixture(stage, first, second, matches.firstOrNull {
                it.id == slots[stage] && it.config.stage == stage && it.config.tournamentId == id
            })
        val semi1 = fixture(MatchStage.SEMI_1, seeds[0], seeds[3])
        val semi2 = fixture(MatchStage.SEMI_2, seeds[1], seeds[2])
        return listOf(semi1, semi2, fixture(MatchStage.FINAL, semi1.winner, semi2.winner))
    }
}

data class PlayoffFixture(val stage: MatchStage, val first: String?, val second: String?, val match: SavedMatch?) {
    val winner: String? get() = match?.takeUnless { it.pendingSync }?.playoffWinner()
}

val MatchState.isTie: Boolean
    get() = result != null && innings.size == 2 && innings[0].runs == innings[1].runs

fun SavedMatch.playoffWinner(): String? {
    if (config.stage == MatchStage.LEAGUE) return null
    val state = Cricket.calculate(config, deliveries)
    if (state.result == null || state.innings.size != 2) return null
    val (first, second) = state.innings
    return when {
        first.runs > second.runs -> config.team1
        second.runs > first.runs -> config.team2
        else -> config.tieWinner.takeIf { it == config.team1 || it == config.team2 }
    }
}

object YouTubeVideo {
    private val idPattern = Regex("[A-Za-z0-9_-]{11}")

    fun isValidId(id: String) = idPattern.matches(id)

    fun parse(value: String): String? {
        val input = value.trim()
        if (isValidId(input)) return input
        val uri = try { java.net.URI(input) } catch (_: java.net.URISyntaxException) { return null }
        if (!uri.scheme.equals("https", true) || uri.userInfo != null || uri.port != -1) return null
        val id = when (uri.host?.lowercase(java.util.Locale.ROOT)) {
            "youtu.be" -> uri.rawPath.removePrefix("/")
            "youtube.com", "www.youtube.com", "m.youtube.com" -> when {
                uri.rawPath == "/watch" -> uri.rawQuery?.split("&")?.firstOrNull { it.startsWith("v=") }?.substring(2)
                uri.rawPath.startsWith("/live/") -> uri.rawPath.removePrefix("/live/")
                else -> null
            }
            else -> null
        }
        return id?.takeIf(::isValidId)
    }
}
