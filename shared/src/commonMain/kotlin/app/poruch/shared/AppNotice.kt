package app.poruch.shared

import app.poruch.domain.AppError

sealed interface AppNotice {
    val isError: Boolean

    data class Failed(val error: AppError) : AppNotice {
        override val isError get() = true
    }

    data class Told(val message: AppMessage) : AppNotice {
        override val isError get() = false
    }

    data class MediaFailed(val count: Int) : AppNotice {
        override val isError get() = true
    }
}

enum class AppMessage {
    JOINED_EVENT, JOINED_WAITLIST, SIGNED_IN,
    EVENT_PUBLISHED, CHANGES_SAVED, PHOTO_ADDED, RECOVERY_SENT, PASSWORD_CHANGED,
    SET_NEW_PASSWORD, EMAIL_CONFIRMED, ZOOM_IN_FOR_MORE,
    REQUEST_SENT, REPORT_SENT, USER_BLOCKED, AGE_CONFIRMED, ACCOUNT_DELETED, RATING_SENT,
    PICK_AFISHA_EVENT
}
