package app.poruch.domain

enum class ArtistKind(val key: String) {
    PERSON("person"), GROUP("group"), COMPANY("company"), SHOW("show");

    companion object {
        fun fromKey(key: String?): ArtistKind? = entries.firstOrNull { it.key == key }
    }
}

enum class ArtistRole(val key: String) {
    HEADLINER("headliner"), SUPPORT("support"), HOST("host");

    companion object {
        fun fromKey(key: String?): ArtistRole = entries.firstOrNull { it.key == key } ?: SUPPORT
    }
}

data class Artist(val id: String, val name: String, val kind: ArtistKind? = null, val role: ArtistRole = ArtistRole.SUPPORT)

data class ArtistHit(val id: String, val name: String, val kind: ArtistKind? = null, val upcoming: Int = 0)
