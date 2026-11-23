package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.domain.ReminderPreferenceStore

class LocalReminderPreference(private val database: PoruchDatabase) : ReminderPreferenceStore {
    /** Рядка нема — увімкнено: справжній замок — дозвіл системи, даний будь-де, не лише з приєднання. */
    override fun enabled(): Boolean =
        database.cacheQueries.readDevice(KEY).executeAsOneOrNull() != "false"

    override fun setEnabled(enabled: Boolean) {
        database.cacheQueries.writeDevice(KEY, enabled.toString())
    }

    override fun digestEnabled(): Boolean =
        database.cacheQueries.readDevice(DIGEST).executeAsOneOrNull() != "false"

    override fun setDigestEnabled(enabled: Boolean) {
        database.cacheQueries.writeDevice(DIGEST, enabled.toString())
    }

    private companion object {
        const val KEY = "device:reminders"
        const val DIGEST = "device:digest"
    }
}
