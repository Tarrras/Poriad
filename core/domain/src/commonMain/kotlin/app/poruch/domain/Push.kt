package app.poruch.domain

enum class PushPlatform(val key: String) { ANDROID("android"), IOS("ios") }

interface PushTokens {
    suspend fun register(token: String, platform: PushPlatform)
    /** [accessToken] — ключ акаунта, під яким токен реєстрували, коли його сесії вже нема. Null — поточна сесія. */
    suspend fun unregister(token: String, accessToken: String? = null)
    /** Без сесії (роль anon): ключа доступу для повтору зберігати не треба. Токен уже в іншого акаунта — сервер нічого не чіпає. */
    suspend fun release(token: String, userId: String)

    suspend fun touchDevice(token: String, platform: PushPlatform, city: String?, interests: List<String>)
    suspend fun forgetDevice(token: String)

    suspend fun setRadar(token: String, platform: PushPlatform, city: String?, artists: List<String>) {}
    suspend fun forgetRadar(token: String) {}

    /** Повний список зон; забуваються разом із пристроєм у [forgetRadar]. */
    suspend fun setZones(token: String, platform: PushPlatform, city: String?, zones: List<Zone>) {}
}

/** [at] — epoch-секунди. */
data class DeviceTouch(val token: String, val city: String?, val interests: List<String>, val at: Long)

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
