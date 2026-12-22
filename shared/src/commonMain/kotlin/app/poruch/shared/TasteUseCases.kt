package app.poruch.shared

import app.poruch.domain.*
import kotlin.time.Instant

internal class TasteUseCases(
    private val tasteStore: TasteStore?,
    private val preferences: PreferencesRepository?,
    private val reminderStore: ReminderPreferenceStore?,
    private val store: AppStore,
    private val analyticsStore: AnalyticsPreferenceStore? = null
) {
    fun save(interests: List<EventCategory>, times: List<TimeSlot>, crowd: Crowd) = store.mutate {
        val answered = Taste(
            interests = interests.filter { it != EventCategory.UNKNOWN }.distinct(),
            times = times.distinct(),
            crowd = crowd,
            answered = true
        )
        PoruchLog.i("taste") {
            "answered: ${answered.interests.size} interests, ${answered.times.size} slots, crowd=${answered.crowd.key}"
        }
        val purpose = store.value.taste.purpose
        PoruchAnalytics.track("onboarding_done", "purpose" to purpose?.key, "skipped" to false)
        apply(answered.copy(purpose = purpose))
        if (store.value.signedIn) preferences?.setInterests(answered.interests)
    }

    fun skipOnboarding() {
        PoruchLog.i("taste") { "onboarding skipped" }
        PoruchAnalytics.track("onboarding_done", "purpose" to store.value.taste.purpose?.key, "skipped" to true)
        apply(store.value.taste.copy(answered = true))
    }

    fun choosePurpose(purpose: Purpose) {
        PoruchAnalytics.track("onboarding_purpose", "purpose" to purpose.key)
        apply(store.value.taste.copy(purpose = purpose))
    }

    fun onboardingStep(step: OnboardingStep, detail: String? = null) = PoruchAnalytics.track(
        "onboarding_step", "step" to step.key, "purpose" to store.value.taste.purpose?.key, "detail" to detail
    )

    fun restartOnboarding() = apply(store.value.taste.copy(answered = false))

    fun toggleInterest(category: EventCategory) = store.mutate {
        if (category == EventCategory.UNKNOWN) return@mutate
        val selected = store.value.taste.interests
        val next = if (category in selected) selected - category else selected + category
        apply(store.value.taste.copy(interests = next))
        if (store.value.signedIn) preferences?.setInterests(next)
    }

    fun setRemindersEnabled(enabled: Boolean) {
        PoruchLog.i("reminders") { if (enabled) "enabled" else "disabled" }
        reminderStore?.setEnabled(enabled)
        store.update { it.copy(remindersEnabled = enabled) }
    }

    fun setDigestEnabled(enabled: Boolean) {
        PoruchLog.i("digest") { if (enabled) "enabled" else "disabled" }
        reminderStore?.setDigestEnabled(enabled)
        store.update { it.copy(digestEnabled = enabled) }
    }

    /** Порожньо — вимкнено; вибір лишається, тож перемикач у профілі поверне дзвоники на місце. */
    fun setDigestBells(bells: List<DigestBell>) {
        val sorted = bells.distinct().sortedBy { it.stop }.take(DigestBell.MAX)
        PoruchAnalytics.track("digest_bells", "bells" to sorted.joinToString("-") { it.stop.toString() })
        if (sorted.isEmpty()) return setDigestEnabled(false)
        reminderStore?.setDigestBells(sorted)
        store.update { it.copy(chosenBells = sorted) }
        setDigestEnabled(true)
    }

    fun digestAskDue(now: Instant): Boolean = store.value.digestEnabled && reminderStore?.digestAsks()?.due(now) == true

    /** [granted] null — «Не зараз» чи змахнули. Дозвіл дано — вмикаємо й нагадування: інакше Android більше б про них не спитав. */
    fun digestPromptAnswered(granted: Boolean?, from: String?, now: Instant) {
        val asks = reminderStore?.digestAsks() ?: DigestAsks()
        PoruchAnalytics.track("digest_prompt", "granted" to (granted == true), "from" to from, "later" to (granted == null), "ask" to asks.count + 1)
        reminderStore?.setDigestAsks(if (granted == null) asks.later(now) else asks.settled(now))
        if (granted != true) return
        setDigestEnabled(true)
        setRemindersEnabled(true)
    }

    fun setAnalyticsEnabled(enabled: Boolean) {
        PoruchLog.i("analytics") { if (enabled) "enabled" else "disabled" }
        analyticsStore?.setEnabled(enabled)
        PoruchAnalytics.enabled = enabled
        store.update { it.copy(analyticsEnabled = enabled) }
    }

    /** Змінені відповіді належать тому, хто їх змінив: гостю (null) чи поточному акаунту. */
    private fun apply(taste: Taste) {
        val owned = taste.copy(interestsOwner = store.value.session.userId)
        tasteStore?.write(owned)
        // ponytail: рахуємо на головному потоці; якщо дотик в онбордингу почне гальмувати — у compute, як DiscoveryEngine.publish.
        store.update { val next = it.copy(taste = owned); if (owned.ranksLike(it.taste)) next else next.ranked() }
    }
}
