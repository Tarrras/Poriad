package app.poruch.domain

enum class PushPlatform(val key: String) { ANDROID("android"), IOS("ios") }

interface PushTokens {
    suspend fun register(token: String, platform: PushPlatform)
    /** [accessToken] — ключ акаунта, під яким токен реєстрували, коли його сесії вже нема. Null — поточна сесія. */
    suspend fun unregister(token: String, accessToken: String? = null)
    /** Без сесії (роль anon): ключа доступу для повтору зберігати не треба. Токен уже в іншого акаунта — сервер нічого не чіпає. */
    suspend fun release(token: String, userId: String)

    /**
     * True — сервер записав пристрій і сам шле йому дайджест; старий сервер чи відмова — false, і планує застосунок.
     * [trips] — чи можна кликати в поїздку: дім сервер бере з [city], іншого він не знає.
     */
    suspend fun touchDevice(
        token: String, platform: PushPlatform, city: String?, interests: List<String>, slots: List<String>, bells: List<Int>, quiet: Boolean,
        trips: Boolean
    ): Boolean
    suspend fun forgetDevice(token: String)

    /** Набір із пуша `digest`; null — такого нема. */
    suspend fun digestSet(id: String): DigestSet? = null

    suspend fun setRadar(token: String, platform: PushPlatform, city: String?, artists: List<String>) {}
    suspend fun forgetRadar(token: String) {}

    /** Повний список зон; забуваються разом із пристроєм у [forgetRadar]. */
    suspend fun setZones(token: String, platform: PushPlatform, city: String?, zones: List<Zone>) {}
}

/**
 * [at] — epoch-секунди. [served] — дайджест цьому пристрою шле сервер ([PushTokens.touchDevice]), локального не плануємо.
 * [trips] — поїздка з пуша годиться: збірка вміє її відкрити, а потяги людина шукає з [city].
 */
data class DeviceTouch(
    val token: String, val city: String?, val interests: List<String>, val at: Long,
    val slots: List<String> = emptyList(), val quiet: Boolean = false, val served: Boolean = false, val bells: List<Int> = emptyList(),
    val trips: Boolean = false
)

/** Назви методів не `read`/`write`: Kotlin/Native інакше перейменував би `write(value:)` у протоколах, які вже реалізує iOS. */
interface DeviceTouchStore {
    fun last(): DeviceTouch?
    fun save(touch: DeviceTouch?)
}

/** Ключа доступу тут нема: запис лежить у звичайному кеші, а знімає [PushTokens.release] за токеном і акаунтом. */
data class PendingUnregister(val token: String, val userId: String)

interface PendingUnregisterStore {
    fun read(): PendingUnregister?
    fun write(value: PendingUnregister?)
}
