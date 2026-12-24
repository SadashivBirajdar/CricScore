package com.sadashiv.cricscore

import com.sadashiv.cricscore.data.DefaultPlayers
import com.sadashiv.cricscore.domain.PlayerProfile
import org.junit.Assert.*
import org.junit.Test

class DefaultPlayersTest {
    @Test fun restoresAll56AssignmentsWithoutChangingPlayerDetails() {
        val moved = PlayerProfile(7, " sadashiv ", "Other", "Captain", "https://example.com/photo.jpg")
        val custom = PlayerProfile(8, "Custom player", "Other", "")
        val restored = DefaultPlayers.restoration(listOf(moved, custom))
        assertEquals(56, restored.size)
        assertEquals(7, restored.map { it.team }.distinct().size)
        assertTrue(restored.groupBy { it.team }.values.all { it.size == 8 })
        assertEquals(moved.copy(team = "PRESIDENTIAL MAVERICKS"), restored.single { it.id == moved.id })
        assertFalse(restored.any { it.id == custom.id })
        assertEquals(55, restored.count { it.id == 0L })
    }

    @Test fun retryPreservesIdentitiesAndDoesNotAddDuplicatePlayers() {
        val initial = DefaultPlayers.restoration(emptyList()).mapIndexed { index, player ->
            player.copy(id = index + 1L)
        }
        assertEquals(initial, DefaultPlayers.restoration(initial))
    }

    @Test fun duplicateDefaultNamesAreRejectedBeforeResetting() {
        try {
            DefaultPlayers.restoration(listOf(
                PlayerProfile(1, "Sadashiv", "One", ""),
                PlayerProfile(2, " SADASHIV ", "Two", "")
            ))
            fail("Expected ambiguous default player names to be rejected")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("Resolve the duplicate"))
        }
    }
}
