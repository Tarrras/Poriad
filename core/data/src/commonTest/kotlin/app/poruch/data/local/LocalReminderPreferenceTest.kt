package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.data.platformDatabaseDriver
import app.poruch.domain.DigestAsks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalReminderPreferenceTest {
    private val database = PoruchDatabase(platformDatabaseDriver())

    @Test
    fun remindersAreOnUntilTurnedOff() {
        assertTrue(LocalReminderPreference(database).enabled())
        LocalReminderPreference(database).setEnabled(false)
        assertFalse(LocalReminderPreference(database).enabled())
        LocalReminderPreference(database).setEnabled(true)
        assertTrue(LocalReminderPreference(database).enabled())
    }

    @Test
    fun digestAsksSurviveRestart() {
        assertEquals(DigestAsks(), LocalReminderPreference(database).digestAsks())
        LocalReminderPreference(database).setDigestAsks(DigestAsks(2, 1_700_000_000_000))
        assertEquals(DigestAsks(2, 1_700_000_000_000), LocalReminderPreference(database).digestAsks())
    }

    @Test
    fun evesSurviveRestart() {
        assertEquals(emptyMap(), LocalReminderPreference(database).eves())
        val eves = mapOf("7f1c" to 1_700_000_000_000, "a2b3" to 1_700_000_100_000)
        LocalReminderPreference(database).setEves(eves)
        assertEquals(eves, LocalReminderPreference(database).eves())
        LocalReminderPreference(database).setEves(emptyMap())
        assertEquals(emptyMap(), LocalReminderPreference(database).eves())
    }
}
