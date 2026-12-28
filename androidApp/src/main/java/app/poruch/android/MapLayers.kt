package app.poruch.android

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.toArgb
import app.poruch.android.ui.PoruchColors
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.MapPaint
import app.poruch.domain.EventCategory
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillExtrusionLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer

private fun paintByCategory(): Expression = Expression.match(
    Expression.get("category"), Expression.color(genrePaint(EventCategory.UNKNOWN).toArgb()),
    *StackCategories.map { Expression.stop(it.key, Expression.color(genrePaint(it).toArgb())) }.toTypedArray()
)

internal fun glowLayer(dark: Boolean) = CircleLayer(GlowLayer, EventSource).withProperties(
    PropertyFactory.circleColor(paintByCategory()),
    PropertyFactory.circleRadius(
        Expression.interpolate(Expression.linear(), Expression.zoom(), Expression.stop(11, 10f), Expression.stop(14, 34f), Expression.stop(17, 90f))
    ),
    PropertyFactory.circleBlur(1f),
    PropertyFactory.circleOpacity(if (dark) MapPaint.glowNight else MapPaint.glowDay),
    PropertyFactory.circlePitchAlignment(Property.CIRCLE_PITCH_ALIGNMENT_MAP),
    PropertyFactory.circlePitchScale(Property.CIRCLE_PITCH_SCALE_MAP)
).withFilter(Expression.not(Expression.has("point_count")))

internal fun buildingsLayer(dark: Boolean) = FillExtrusionLayer(BuildingsLayer, "openmaptiles").withSourceLayer("building").withProperties(
    PropertyFactory.fillExtrusionHeight(Expression.get("render_height")),
    PropertyFactory.fillExtrusionBase(Expression.get("render_min_height")),
    PropertyFactory.fillExtrusionColor((if (dark) MapPaint.roofNight else MapPaint.roofDay).toArgb()),
    PropertyFactory.fillExtrusionOpacity(0.92f),
    PropertyFactory.visibility(Property.NONE)
).apply { minZoom = BuildingsZoom.toFloat() }

internal fun beamLayer() = FillExtrusionLayer(BeamLayer, BeamSource).withProperties(
    PropertyFactory.fillExtrusionColor(paintByCategory()),
    PropertyFactory.fillExtrusionHeight(180f),
    PropertyFactory.fillExtrusionBase(0f),
    PropertyFactory.fillExtrusionOpacity(MapPaint.beam),
    PropertyFactory.fillExtrusionVerticalGradient(true),
    PropertyFactory.visibility(Property.NONE)
)

internal fun androidx.compose.ui.graphics.Color.hex() = "#%06X".format(toArgb() and 0xFFFFFF)

/** Стос до трьох квитків жанрів кластера: назва картинки — `poruch-stack-` і біт на кожен жанр. */
internal fun clusterLayer(colors: PoruchColors) = SymbolLayer(ClusterLayer, EventSource).withProperties(
    PropertyFactory.iconImage(
        Expression.concat(
            Expression.literal(StackPrefix),
            *StackCategories.map { Expression.toString(Expression.get("f_${it.key}")) }.toTypedArray()
        )
    ),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true),
    PropertyFactory.textField(Expression.toString(Expression.get("events"))),
    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
    PropertyFactory.textSize(15f),
    PropertyFactory.textColor(colors.canvas.toArgb()),
    PropertyFactory.textAllowOverlap(true),
    PropertyFactory.textIgnorePlacement(true)
).withFilter(Expression.has("point_count"))

/** Місце, куди можна прийти без події: порожнє кільце кольору жанру, завжди менше за мітку події. */
internal fun ringLayer(colors: PoruchColors): CircleLayer {
    // Обвід MapLibre малює назовні від радіуса, тож віднімаємо його: розміри в токенах — по зовнішньому краю.
    fun radius(size: Float) = Expression.switchCase(
        Expression.eq(Expression.get("open"), Expression.literal(true)),
        Expression.literal(size * MapPaint.ringOpen - MapPaint.ringStroke), Expression.literal(size - MapPaint.ringStroke)
    )
    return CircleLayer(RingLayer, RingSource).withProperties(
        PropertyFactory.circleColor(colors.surface.toArgb()),
        PropertyFactory.circleRadius(
            Expression.interpolate(
                Expression.linear(), Expression.zoom(),
                Expression.stop(11, radius(MapPaint.ringFar)), Expression.stop(15, radius(MapPaint.ringNear))
            )
        ),
        PropertyFactory.circleStrokeColor(paintByCategory()),
        PropertyFactory.circleStrokeWidth(MapPaint.ringStroke)
    )
}

/**
 * Крапки межі району — символами, а не `line-dasharray`: пунктирний шар на Android часом не малювався зовсім. Під ними —
 * підкладка [districtCasingLayer], бо на вулицях і воді тонка лінія губилась.
 */
internal fun districtLayer() = SymbolLayer(DistrictLayer, DistrictSource).withProperties(
    PropertyFactory.symbolPlacement(Property.SYMBOL_PLACEMENT_LINE),
    PropertyFactory.symbolSpacing(DistrictDotSpacing),
    PropertyFactory.iconImage(DistrictDotIcon),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
)

internal fun districtCasingLayer(colors: PoruchColors) = LineLayer(DistrictCasingLayer, DistrictSource).withProperties(
    PropertyFactory.lineColor(colors.surface.toArgb()),
    PropertyFactory.lineOpacity(0.7f),
    PropertyFactory.lineWidth(7f),
    PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
)

internal const val DistrictDot = 3.5f
private const val DistrictDotSpacing = 8f

/** Значок і порядок ставить ефект вибору в [EventMap]. */
internal fun pinLayer() = SymbolLayer(PinLayer, EventSource).withProperties(
    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
    PropertyFactory.iconAllowOverlap(true),
    PropertyFactory.iconIgnorePlacement(true)
).withFilter(Expression.not(Expression.has("point_count")))

internal fun pinCountLayer(colors: PoruchColors) = SymbolLayer(PinCountLayer, EventSource).withProperties(
    PropertyFactory.textField(Expression.toString(Expression.get("count"))),
    PropertyFactory.textFont(arrayOf("Noto Sans Bold")),
    PropertyFactory.textSize(11f),
    PropertyFactory.textColor(colors.onBrand.toArgb()),
    PropertyFactory.textHaloColor(colors.brand.toArgb()),
    PropertyFactory.textHaloWidth(9f),
    // Зсув у em (кегль 11) до правого верхнього кута корінця. Не translate: той у нахилі стискався з площиною мапи, і
    // число сповзало на низ корінця.
    PropertyFactory.textOffset(arrayOf(17f / 11f, -56f / 11f)),
    PropertyFactory.textAllowOverlap(true),
    PropertyFactory.textIgnorePlacement(true)
).withFilter(
    Expression.all(
        Expression.not(Expression.has("point_count")),
        Expression.gt(Expression.get("count"), Expression.literal(1))
    )
)

internal fun chosenPointLayer() = SymbolLayer(PointLayer, PointSource).withProperties(
    PropertyFactory.iconImage(ChosenPointIcon),
    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
    PropertyFactory.iconAllowOverlap(true)
)
