package app.poruch.android.feature.onboarding

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.poruch.android.R
import app.poruch.android.ui.GenreTag
import app.poruch.android.ui.Motion
import app.poruch.android.ui.Paper
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.everyWords
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.pressable
import app.poruch.android.platform.digestText
import app.poruch.domain.EventCategory
import app.poruch.domain.WeekendDigest
import kotlinx.coroutines.delay

/** [time] — коли прийде; null — «зараз» і «N хв тому» за місцем у стосі. */
internal data class PushNote(val category: EventCategory, val tag: String, val title: String, val body: String, val time: String? = null)

internal fun digestNote(context: Context, digest: WeekendDigest, timed: Boolean = false): PushNote {
    val (title, body) = digestText(context, digest)
    return PushNote(
        EventCategory.TOURS, context.resources.everyWords(digest.period.bell), title, body, if (timed) "${digest.period.bell.hour}:00" else null
    )
}

/** Сповіщення падають згори в стос щодві з гаком секунди; дотик зупиняє назавжди, поза екраном стоять. */
@Composable
internal fun PushStack(notes: List<PushNote>, modifier: Modifier = Modifier) {
    val reduced = Poruch.reducedMotion
    var index by rememberSaveable { mutableIntStateOf(0) }
    var prep by remember { mutableStateOf(false) }
    var stopped by rememberSaveable { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(stopped, reduced, notes.size) {
        if (stopped || reduced || notes.size < 2) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                delay(2800)
                prep = true
                delay(40)
                index++
                prep = false
            }
        }
    }
    val count = notes.size
    Box(modifier.fillMaxWidth().height(300.dp).pressable(role = null, pressedScale = 1f) { stopped = true }) {
        notes.forEachIndexed { offset, note ->
            val position = ((index - offset) % count + count) % count
            val entering = prep && position == count - 1
            val spot = if (entering) SPOTS.first() else SPOTS[1 + minOf(position, SPOTS.size - 2)]
            val spec = if (entering || reduced) snap<Float>() else tween(650, easing = Motion.springy)
            val y by animateFloatAsState(spot.y, spec, label = "push-y")
            val scale by animateFloatAsState(spot.scale, spec, label = "push-scale")
            val alpha by animateFloatAsState(spot.alpha, if (entering || reduced) snap() else tween(400), label = "push-alpha")
            PushCard(
                note, position,
                Modifier.zIndex(count - position + if (entering) 10f else 0f).graphicsLayer {
                    transformOrigin = TransformOrigin(0.5f, 0f)
                    translationY = y.dp.toPx(); scaleX = scale; scaleY = scale; this.alpha = alpha
                }.then(if (position != 0) Modifier.clearAndSetSemantics { } else Modifier)
            )
        }
    }
}

private data class Spot(val y: Float, val scale: Float, val alpha: Float)

private val SPOTS = listOf(Spot(-36f, 0.94f, 0f), Spot(0f, 1f, 1f), Spot(112f, 0.95f, 0.92f), Spot(208f, 0.9f, 0.6f), Spot(270f, 0.86f, 0f))

@Composable
internal fun PushCard(note: PushNote, position: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        // Тінь лише передній: у напівпрозорих задніх вона лишає темну смугу на краю.
        modifier.fillMaxWidth().shadow(if (position == 0) 14.dp else 0.dp, shape).background(Paper.face, shape).padding(14.dp)
            .semantics(mergeDescendants = true) { },
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        BrandMark(40.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GenreTag(note.tag, genrePaint(note.category), genrePrint(note.category), size = 11f)
                Spacer(Modifier.weight(1f))
                Text(
                    note.time ?: if (position == 0) stringResource(R.string.onboarding_push_now)
                    else (if (position == 1) 3 else 20).let { pluralStringResource(R.plurals.onboarding_minutes_ago, it, it) },
                    fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Paper.printSoft
                )
            }
            Text(note.title, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = Paper.print, maxLines = 2, modifier = Modifier.padding(top = 7.dp))
            Text(note.body, fontSize = 14.sp, lineHeight = 18.sp, color = Paper.note, maxLines = 2, modifier = Modifier.padding(top = 2.dp))
        }
    }
}
