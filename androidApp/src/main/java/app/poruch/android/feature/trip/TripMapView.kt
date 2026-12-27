package app.poruch.android.feature.trip

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.home.capped
import app.poruch.android.ui.*
import app.poruch.domain.EventCategory
import app.poruch.domain.TripCity
import app.poruch.domain.TripMap
import app.poruch.domain.TripPoint
import app.poruch.shared.TripCard

private const val LABELS = 6
/** Поле мапи ліворуч і праворуч: крапка Ужгорода лежить на самому краю контуру. */
private const val EDGE = 8.0

/**
 * Мапа без тайлів: контур і місця міст — [TripMap], усі розміри — у його одиницях. TalkBack її не читає: список квитків
 * під нею — повна заміна.
 */
@Composable
fun TripMapView(trips: List<TripCard>, city: String?, cities: List<TripCity>, modifier: Modifier = Modifier, onPick: (String) -> Unit) {
    val colors = Poruch.colors
    val reduced = Poruch.reducedMotion
    val measurer = rememberTextMeasurer()
    val chosen = trips.firstOrNull { it.trip.city.city == city } ?: trips.first()
    val home = chosen.trip.home
    // Обране — перше, далі дім: перші в списку мають перевагу за місце.
    val named = listOf(chosen.trip.city to true, home to false) + (trips.take(LABELS) - chosen).map { it.trip.city to false }
    val hours = trips.associate { it.trip.city.city to stringResource(R.string.trips_map_label, it.trip.city.city, it.hours) }
    val label = PoruchType.descriptor.copy(fontSize = capped(12f, 1.5f).sp, lineHeight = capped(12f, 1.5f).sp, color = colors.ink)
    val drawn = remember(chosen.trip.city.city) { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(drawn) { drawn.animateTo(1f, Motion.quick(reduced)) }
    Spacer(
        modifier.fillMaxWidth().aspectRatio(((TripMap.WIDTH + EDGE * 2) / TripMap.HEIGHT).toFloat())
            .decorative()
            .pointerInput(trips) {
                val scale = size.width / (TripMap.WIDTH + EDGE * 2)
                detectTapGestures { tap ->
                    // Зона дотику крапки — 48 dp.
                    trips.map { it.trip.city.city to (TripMap.place(it.trip.city).on(scale) - tap).getDistance() }
                        .minBy { it.second }.takeIf { it.second <= 24.dp.toPx() }?.let { onPick(it.first) }
                }
            }
            .drawWithCache {
                val scale = size.width / (TripMap.WIDTH + EDGE * 2)
                fun px(units: Double) = (units * scale).toFloat()
                val land = TripMap.outline.path(scale).apply { close() }
                val from = TripMap.place(home)
                val to = TripMap.place(chosen.trip.city)
                val points = TripMap.way(from, to)
                val way = PathMeasure().apply { setPath(points.path(scale), false) }
                val texts = named.map { (city, bold) ->
                    measurer.measure(hours[city.city] ?: city.city, label.copy(fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium))
                }
                val sizes = texts.map { TripPoint(it.size.width / scale, it.size.height / scale) }
                val rings = cities.filter { it.city != home.city && it.city !in hours }.map(TripMap::place)
                val dots = named.map { it.first } + trips.map { it.trip.city }.filter { city -> named.none { it.first.city == city.city } }
                val boxes = TripMap.captions(sizes, dots.map(TripMap::place), rings, points)
                val clear = TripMap.rings(rings, boxes)
                val outline = Stroke(px(1.5), join = StrokeJoin.Round)
                val halo = Stroke(px(7.0), join = StrokeJoin.Round)
                val dash = Stroke(px(3.0), pathEffect = PathEffect.dashPathEffect(floatArrayOf(px(7.0), px(7.0))))
                val part = Path()
                onDrawBehind {
                    drawPath(land, colors.brandContainer)
                    drawPath(land, colors.inkTertiary.copy(alpha = 0.4f), style = outline)
                    clear.forEach { drawCircle(colors.inkTertiary.copy(alpha = 0.6f), px(5.0), it.on(scale), style = Stroke(px(2.0))) }
                    part.rewind()
                    way.getSegment(0f, way.length * drawn.value, part)
                    drawPath(part, colors.accentText, style = dash)
                    drawCircle(colors.ink, px(8.0), from.on(scale))
                    (trips - chosen + chosen).forEach {
                        val at = TripMap.place(it.trip.city).on(scale)
                        val radius = if (it == chosen) 10.0 + 4 * drawn.value else 10.0
                        drawCircle(colors.surface, px(radius + 1.5), at)
                        drawCircle(genrePaint(EventCategory.fromKey(it.trip.event.category)), px(radius - 1.5), at)
                    }
                    texts.zip(boxes).forEach { (text, box) ->
                        if (box == null) return@forEach
                        val at = TripPoint(box.left, box.top).on(scale)
                        clipPath(land) { drawText(text, colors.brandContainer, at, drawStyle = halo) }
                        // Без Fill текст лишився б обведенням: стиль попереднього малювання тримається в TextLayoutResult.
                        drawText(text, colors.ink, at, drawStyle = Fill)
                    }
                }
            }
    )
}

private fun List<TripPoint>.path(scale: Double) = Path().apply {
    forEachIndexed { i, point -> point.on(scale).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
}

private fun TripPoint.on(scale: Double) = Offset(((x + EDGE) * scale).toFloat(), (y * scale).toFloat())
