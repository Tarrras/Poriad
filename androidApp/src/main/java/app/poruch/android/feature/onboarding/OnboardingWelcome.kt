package app.poruch.android.feature.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.poruch.android.ui.Corner
import app.poruch.android.ui.Motion
import app.poruch.android.ui.PanelTone
import app.poruch.android.ui.Paper
import app.poruch.android.ui.paperDrop
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.TicketShape
import app.poruch.android.ui.categoryIcon
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.heavy
import app.poruch.android.ui.panelColors
import app.poruch.domain.EventCategory
import kotlinx.coroutines.delay
import kotlin.math.abs
import app.poruch.android.ui.perforation

/** Вітання: пʼять жанрових квитків розкриваються з-за головного, як карти в руці (пружина 900 мс). */
@Composable
internal fun WelcomeFan(cards: List<Pair<EventCategory, String>>, slogan: String, modifier: Modifier = Modifier, height: Dp = FAN_HEIGHT) {
    val reduced = Poruch.reducedMotion
    var fanned by rememberSaveable { mutableStateOf(reduced) }
    LaunchedEffect(Unit) { if (!fanned) { delay(250); fanned = true } }
    Box(
        modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(Corner.panel)).background(panelColors(PanelTone.Orange).fill)
            .clearAndSetSemantics { contentDescription = slogan.replace("\n", " ") },
        contentAlignment = Alignment.Center
    ) {
        // Нижчий телефон стискає всю сцену, а не насуває головний квиток на віяло.
        Box(Modifier.fillMaxWidth().requiredHeight(FAN_HEIGHT).graphicsLayer { scaleX = height / FAN_HEIGHT; scaleY = scaleX }) {
            cards.forEachIndexed { index, (category, label) ->
                val spec = live(tween<Float>(900, delayMillis = abs(index - 2) * 80, easing = Motion.springy))
                val turn by animateFloatAsState(if (fanned) FAN[index] else 0f, spec, label = "fan-turn")
                val rise by animateFloatAsState(if (fanned) 1f else 0f, spec, label = "fan-rise")
                FanCard(
                    category, label,
                    Modifier.align(Alignment.TopCenter).padding(top = 44.dp).zIndex(index + 1f).graphicsLayer {
                        transformOrigin = TransformOrigin(0.5f, 1.5f)
                        rotationZ = turn
                        translationY = (1f - rise) * 70.dp.toPx()
                        scaleX = 0.92f + 0.08f * rise; scaleY = scaleX
                    }
                )
            }
            val spec = live(tween<Float>(900, delayMillis = 250, easing = Motion.springy))
            val rise by animateFloatAsState(if (fanned) 1f else 0f, spec, label = "fan-front")
            FrontTicket(
                slogan,
                Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp).zIndex(9f).graphicsLayer {
                    rotationZ = -2f * rise
                    translationY = (1f - rise) * 40.dp.toPx()
                    scaleX = 0.94f + 0.06f * rise; scaleY = scaleX
                }
            )
        }
    }
}

private val FAN_HEIGHT = 396.dp
private val FAN = listOf(-34f, -17f, 0f, 17f, 34f)

@Composable
private fun FanCard(category: EventCategory, label: String, modifier: Modifier) {
    val shape = TicketShape(132.dp, vertical = true, radius = Corner.ticket, notch = 7.dp)
    Column(
        modifier.size(124.dp, 196.dp).paperDrop(shape).clip(shape).background(Paper.face)
    ) {
        Box(
            Modifier.fillMaxWidth().height(64.dp).background(genrePaint(category))
                .perforation(Paper.face, 0.dp, across = false, fromEnd = true),
            contentAlignment = Alignment.Center
        ) { Icon(categoryIcon(category), null, Modifier.size(30.dp), tint = genrePrint(category)) }
        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(label, style = heavy(20f), color = Paper.print, maxLines = 1, softWrap = false)
            Box(Modifier.size(70.dp, 5.dp).background(Paper.line, CircleShape))
            Box(Modifier.size(44.dp, 5.dp).background(Paper.line, CircleShape))
        }
    }
}

@Composable
private fun FrontTicket(slogan: String, modifier: Modifier) {
    val shape = TicketShape(88.dp, radius = Corner.ticketLarge, notch = 9.dp)
    Row(modifier.size(300.dp, 168.dp).paperDrop(shape, 8.dp).clip(shape).background(Paper.face)) {
        Box(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
            Text(slogan, style = heavy(40f, 37.6f, -0.8f), color = Paper.print, maxLines = 2)
        }
        Box(
            Modifier.width(88.dp).fillMaxHeight().background(Paper.print).perforation(Paper.face, 0.dp, across = true, inset = 12.dp),
            contentAlignment = Alignment.Center
        ) { BrandMark(46.dp) }
    }
}
