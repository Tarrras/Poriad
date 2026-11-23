package app.poruch.domain

enum class RefundPolicy(val key: String) {
    BEFORE_48H("before_48h"),
    BEFORE_24H("before_24h"),
    CANCEL_ONLY("cancel_only");

    companion object {
        fun of(key: String?): RefundPolicy? = entries.firstOrNull { it.key == key }
    }
}
