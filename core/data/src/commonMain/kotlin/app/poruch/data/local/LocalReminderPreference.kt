package app.poruch.data.local

import app.poruch.data.cache.PoruchDatabase
import app.poruch.domain.DigestAsks
import app.poruch.domain.DigestBell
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

    override fun digestBells(): List<DigestBell>? =
        database.cacheQueries.readDevice(DIGEST_BELLS).executeAsOneOrNull()?.split(',')
            ?.mapNotNull { it.toIntOrNull()?.takeIf { stop -> stop in 0 until DigestBell.STOPS }?.let(::DigestBell) }?.takeIf { it.isNotEmpty() }

    override fun setDigestBells(bells: List<DigestBell>) {
        database.cacheQueries.writeDevice(DIGEST_BELLS, bells.joinToString(",") { it.stop.toString() })
    }

    override fun digestAsks(): DigestAsks {
        val (count, at) = database.cacheQueries.readDevice(DIGEST_ASKS).executeAsOneOrNull()?.split(':')?.takeIf { it.size == 2 }
            ?: return DigestAsks()
        return DigestAsks(count.toIntOrNull() ?: 0, at.toLongOrNull() ?: 0)
    }

    override fun setDigestAsks(asks: DigestAsks) {
        database.cacheQueries.writeDevice(DIGEST_ASKS, "${asks.count}:${asks.lastAtEpochMillis}")
    }

    override fun eves(): Map<String, Long> =
        database.cacheQueries.readDevice(EVES).executeAsOneOrNull().orEmpty().split(',')
            .mapNotNull { row -> row.substringAfter('=', "").toLongOrNull()?.let { row.substringBefore('=') to it } }.toMap()

    override fun setEves(eves: Map<String, Long>) {
        database.cacheQueries.writeDevice(EVES, eves.entries.joinToString(",") { "${it.key}=${it.value}" })
    }

    private companion object {
        const val KEY = "device:reminders"
        const val DIGEST = "device:digest"
        const val DIGEST_BELLS = "device:digest_bells"
        const val DIGEST_ASKS = "device:digest_asks"
        const val EVES = "device:reminder_eves"
    }
}
