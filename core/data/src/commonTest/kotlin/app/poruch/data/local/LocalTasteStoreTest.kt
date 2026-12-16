package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.data.platformDatabaseDriver
import app.poruch.domain.Purpose
import app.poruch.domain.Taste
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LocalTasteStoreTest {
    private val database = PoruchDatabase(platformDatabaseDriver())

    @Test
    fun thePurposeStaysOnTheDevice() {
        assertNull(LocalTasteStore(database).read().purpose)
        LocalTasteStore(database).write(Taste(answered = true, purpose = Purpose.FIRST_MEETUP))
        assertEquals(Purpose.FIRST_MEETUP, LocalTasteStore(database).read().purpose)

        database.cacheQueries.writeDevice("device:taste", """{"interests":["music"],"times":[],"crowd":"any","answered":true}""")
        assertNull(LocalTasteStore(database).read().purpose, "answers saved before the question have no purpose")
    }
}
