package app.poruch.domain

enum class MediaKind(val key: String) {
    PHOTO("photo"), VIDEO("video");

    companion object {
        fun fromKey(key: String?): MediaKind? = entries.firstOrNull { it.key == key }
    }
}

data class EventMedia(val kind: MediaKind, val url: String, val poster: String? = null)

/** Файли вантажаться лише з публікацією: сховище пускає файл лише до наявної події (`private.owns_image_path`). */
sealed interface DraftMedia {
    val kind: MediaKind

    data class Remote(val media: EventMedia) : DraftMedia {
        override val kind get() = media.kind
    }

    data class Copied(val media: EventMedia) : DraftMedia {
        override val kind get() = media.kind
    }

    /** Порівнюємо за [key] від платформи: відбиток чернетки ([CreationIdentityStore]) не має залежати від байтів. */
    class Local(val key: String, override val kind: MediaKind, val bytes: MediaBytes, val poster: MediaBytes? = null) : DraftMedia {
        override fun equals(other: Any?) = other is Local && other.key == key && other.kind == kind
        override fun hashCode() = key.hashCode()
        override fun toString() = "Local(${kind.key} $key)"
    }
}

/** Кличеться не на головному потоці. */
fun interface MediaBytes {
    fun read(): ByteArray
}

object MediaRules {
    /** Як `private.assert_media`. */
    const val MAX_ITEMS = 5

    /** Бакет `event-videos` приймає до 50 МБ, але це для вебу без стиснення: кожен перегляд — наш трафік Storage. */
    const val VIDEO_MAX_BYTES = 8 * 1024 * 1024
    const val VIDEO_MAX_SECONDS = 30
}
