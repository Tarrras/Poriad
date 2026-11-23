package app.poruch.android.feature

import app.poruch.domain.Event
import app.poruch.shared.PoruchApp

/**
 * Картки не несуть медіа: без цього «Повторити» й пост для Threads пішли б лише з обкладинкою. null — деталі не доїхали
 * (збій уже показав банер спільного шару), і дія не йде без медіа. Як `withMedia` на iOS.
 */
internal suspend fun PoruchApp.withMedia(event: Event): Event? {
    if (event.mediaLoaded) return event
    known(event.id)?.let { return it }
    reloadEvent(event.id)
    return state.value.detail.takeIf { it.failure == null && !it.loading }?.event?.takeIf { it.id == event.id && it.mediaLoaded }
}

internal fun PoruchApp.known(id: String): Event? = state.value.let { shared ->
    (listOfNotNull(shared.detail.event) + shared.library.myEvents).firstOrNull { it.id == id && it.mediaLoaded }
}
