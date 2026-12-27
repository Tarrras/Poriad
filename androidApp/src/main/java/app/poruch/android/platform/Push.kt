package app.poruch.android.platform

import android.app.ActivityManager
import android.content.Context
import app.poruch.android.MainActivity
import app.poruch.domain.ChatAlert
import app.poruch.domain.PoruchLog
import app.poruch.domain.PushPlatform
import app.poruch.domain.RequestAlert
import app.poruch.shared.PoruchApp
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import org.koin.android.ext.android.inject

/** Firebase ініціалізує плагін google-services (`src/<flavor>/google-services.json`) ще до `Application.onCreate`. */
object Push {
    fun start(context: Context, app: PoruchApp) {
        if (FirebaseApp.getApps(context).isEmpty()) { PoruchLog.i("push") { "firebase not configured; local alerts only" }; return }
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token -> app.pushTokenChanged(token, PushPlatform.ANDROID) }
            .addOnFailureListener { PoruchLog.report("push", "token failed", it) }
    }
}

/** Сервер шле лише data-повідомлення, тож сповіщення малюємо самі тими самими каналами, що й локальні. */
class PushService : FirebaseMessagingService() {
    private val app: PoruchApp by inject()

    override fun onNewToken(token: String) {
        app.pushTokenChanged(token, PushPlatform.ANDROID)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val kind = data["kind"] ?: return
        if (kind == "winback") {
            AlarmReminderScheduler.showWinback(this, data["title"].orEmpty(), data["body"].orEmpty(), data["step"]?.toIntOrNull() ?: 1)
            return
        }
        if (kind == "digest") {
            val digest = data["digestId"] ?: return
            val trip = data["trip"]
            val open = if (trip != null) MainActivity.openTripDigest(this, digest, data["period"].orEmpty(), data["home"] ?: return, trip, data["saturday"] ?: return)
                else MainActivity.openServerDigest(this, digest, data["period"].orEmpty(), data["angle"].orEmpty())
            AlarmReminderScheduler.showServerDigest(this, data["title"].orEmpty(), data["body"].orEmpty(), open)
            return
        }
        val eventId = data["eventId"]
        val placeId = data["placeId"]
        val artistId = data["artistId"]
        // Пуш про кілька нових подій закладу чи артиста — без події, лише з ним; усі інші кажуть про подію.
        if (eventId == null && !(kind == "place" && placeId != null) && !(kind == "artist" && artistId != null)) return
        val title = data["title"].orEmpty()
        val body = data["body"].orEmpty()
        val alerts = RequestNotificationCenter(this)
        when (kind) {
            // Цей чат зараз на екрані: повідомлення й так видно, дзвонити нема про що.
            "chat" -> if (eventId != null && !(foreground() && app.state.value.chat?.eventId == eventId)) {
                val (author, text) = body.split(": ", limit = 2).let { if (it.size == 2) it[0] to it[1] else "" to body }
                ChatNotificationCenter(this).notifyMessages(listOf(ChatAlert(eventId, title, 1, author, text)))
            }
            // `threadId` — хто питає. Ця розмова відкрита — нема про що дзвонити.
            "question" -> data["threadId"]?.let { thread ->
                val open = app.state.value.chat?.let { it.eventId == eventId && it.thread == thread } == true
                if (eventId != null && !(foreground() && open)) ChatNotificationCenter(this).notifyQuestion(eventId, thread, title, body)
            }
            "request" -> eventId?.let {
                if (body.isNotBlank()) alerts.notifyRequest(it, title, body) else alerts.notify(listOf(RequestAlert(it, title, 1)))
            }
            "joined" -> eventId?.let { alerts.notifyJoined(it, title, body) }
            "moved", "cancelled" -> eventId?.let { alerts.notifyEventChange(it, title, body, kind) }
            // Сервер шле їх лише з `decision` у features пристрою.
            "approved", "declined", "promoted" -> eventId?.let { alerts.notifyDecision(it, title, body, kind) }
            "organizer" -> eventId?.let { alerts.notifyFollowed(kind, it, null, title, body) }
            "place" -> placeId?.let { alerts.notifyFollowed(kind, eventId, it, title, body) }
            "artist" -> alerts.notifyFollowed(kind, eventId, null, title, body, artistId)
            "zone" -> eventId?.let { alerts.notifyFollowed(kind, it, null, title, body) }
            "companion" -> eventId?.let { alerts.notifyCompanion(it, title, body) }
            "company" -> eventId?.let { alerts.notifyCompany(it, title, body) }
        }
        app.pushReceived(kind, data["key"].orEmpty(), eventId)
    }

    private fun foreground() = ActivityManager.RunningAppProcessInfo().also(ActivityManager::getMyMemoryState)
        .importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
}
