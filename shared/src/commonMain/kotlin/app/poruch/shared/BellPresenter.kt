package app.poruch.shared

import app.poruch.domain.DigestBell
import app.poruch.domain.DigestPeriod
import app.poruch.domain.DigestPool
import app.poruch.domain.DigestRules
import app.poruch.domain.WeekendDigest
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/** Пів доби стрічки тижня: [bell] — місце дзвоника в [BellScreenState.bells], −1 — жоден про неї не скаже. */
data class BellCell(val bell: Int, val mix: List<GenreShare>) {
    val count: Int get() = mix.sumOf { it.count }
}

/**
 * Аркуш «Дзвоник на тижні» (docs/digest-bell.md). [bells] — у порядку, як їх ставили, рухається [active]. [cells] — 15
 * половин доби від вечора неділі. [digest] — справжнє перше сповіщення активного дзвоника; null — подій замало, він промовчить.
 * [on] — дзвоники вже діють; [changed] — стоять не там, де збережено.
 */
data class BellScreenState(
    val bells: List<DigestBell>,
    val active: Int = 0,
    val ready: Boolean = false,
    val cells: List<BellCell> = emptyList(),
    val digest: WeekendDigest? = null,
    val on: Boolean = false,
    val changed: Boolean = true
) {
    val bell: DigestBell get() = bells[active]
    val canAdd: Boolean get() = bells.size < DigestBell.MAX
}

/** [period] — «Підбірка», з якої відкрили; null — профіль. [allowed] — дозвіл системи: без нього збережене ще не діє. */
class BellPresenter(
    private val app: PoruchApp,
    private val period: DigestPeriod?,
    allowed: Boolean,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.System
) {
    constructor(app: PoruchApp, period: DigestPeriod?, allowed: Boolean) :
        this(app, period, allowed, CoroutineScope(SupervisorJob() + Dispatchers.Main))

    private val saved = if (allowed) app.state.value.digestBells else emptyList()
    private var pool = DigestPool(emptyList(), null)
    private val current = MutableStateFlow(start())
    val state: StateFlow<BellScreenState> = current.asStateFlow()

    init {
        scope.launch {
            pool = app.digestPool()
            show(current.value.copy(ready = true))
        }
    }

    private fun start(): BellScreenState {
        val bells = saved.ifEmpty { listOf(period?.bell ?: app.state.value.let { it.chosenBells ?: DigestRules.bells(it.taste.times) }.first()) }
        return derive(BellScreenState(bells, bells.indexOf(period?.bell).coerceAtLeast(0), on = saved.isNotEmpty()))
    }

    /** На зайняту зупинку дзвоник не стає. */
    fun move(stop: Int) {
        val now = current.value
        if (stop !in 0 until DigestBell.STOPS || now.bells.any { it.stop == stop }) return
        show(now.copy(bells = now.bells.mapIndexed { i, bell -> if (i == now.active) DigestBell(stop) else bell }))
    }

    fun select(index: Int) {
        if (index in current.value.bells.indices) show(current.value.copy(active = index))
    }

    /** Другий стає на іншу половину тижня: до вечора середи — на четвер, далі — на вечір неділі. */
    fun add() {
        val now = current.value
        if (!now.canAdd) return
        val other = if (now.bell.stop >= HALF_WEEK) DigestPeriod.WEEKDAYS.bell else DigestPeriod.WEEKEND.bell
        show(now.copy(bells = now.bells + other, active = now.bells.size))
    }

    fun remove() {
        val now = current.value
        if (now.bells.size > 1) show(now.copy(bells = now.bells - now.bell, active = 0))
    }

    fun save() = app.setDigestBells(current.value.bells)

    fun off() = app.setDigestBells(emptyList())

    /** Відповідь системи на «Надсилати …»; відмова збереженого не міняє. */
    fun answered(granted: Boolean) {
        if (granted) save()
        app.digestPromptAnswered(granted, FROM)
    }

    fun observe(onChange: (BellScreenState) -> Unit): Subscription {
        val job = scope.launch { state.collect { onChange(it) } }
        return Subscription { job.cancel() }
    }

    fun close() = scope.cancel()

    private fun show(next: BellScreenState) {
        current.value = derive(next)
    }

    private fun derive(next: BellScreenState): BellScreenState {
        val week = DigestRules.week(pool, next.bells, clock.now(), TimeZone.currentSystemDefault())
        return next.copy(
            cells = week.cells.map { cell -> BellCell(cell.bell, cell.mix.map { (category, count) -> GenreShare(category, count) }) },
            digest = week.digests[next.active], changed = next.bells.toSet() != saved.toSet()
        )
    }

    private companion object {
        const val FROM = "collection"
        const val HALF_WEEK = 6
    }
}
