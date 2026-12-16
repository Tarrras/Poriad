package app.poruch.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import app.poruch.android.ui.PoruchColors
import app.poruch.android.ui.categories
import app.poruch.android.ui.categoryIcon
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.Paper
import app.poruch.domain.EventCategory
import org.maplibre.android.maps.Style

private fun iconName(category: EventCategory) = "poruch-pin-${category.key}"

/** Шрифт підпису вибраного піна: читається з ресурсів раз на процес. */
private var labelFace: Typeface? = null

internal fun labelTypeface(context: Context): Typeface? = labelFace
    ?: runCatching { ResourcesCompat.getFont(context, R.font.sofia_sans_condensed_extrabold) }.getOrNull()?.also { labelFace = it }

internal fun registerImages(context: Context, style: Style, colors: PoruchColors, density: Float) {
    val surface = colors.surface.toArgb()
    // З невідомою: її ключ порожній, і пін такої події бере нейтральний значок, а не зникає.
    EventCategory.entries.forEach { category -> style.addImage(iconName(category), stubPinBitmap(context, category, density)) }
    style.addImage(ChosenPointIcon, pinBitmap(context, categoryIcon(EventCategory.SOCIAL), colors.brand.toArgb(), surface, true, density))
    style.addImage(DistrictDotIcon, dotBitmap(colors.ink.toArgb(), density))
}

private fun dotBitmap(color: Int, density: Float): Bitmap {
    val size = (DistrictDot * density).toInt().coerceAtLeast(2)
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        Canvas(bitmap).drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }
}

/**
 * Пін-корінець з превʼю: квадрат 38 жанрової фарби зі значком, ніжка й слід. З [label] — вибраний: 42, ширший, з часом і
 * назвою. Ніжка посередині картинки, бо мапа ставить центр низу на точку події.
 */
internal fun stubPinBitmap(context: Context, category: EventCategory, density: Float, label: String? = null, typeface: Typeface? = null): Bitmap {
    val fill = genrePaint(category).toArgb()
    val ink = genrePrint(category).toArgb()
    val side = (if (label == null) 38f else 42f) * density
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 15f * density; this.typeface = typeface ?: Typeface.DEFAULT_BOLD }
    val textWidth = label?.let { minOf(text.measureText(it), 180f * density) + 12f * density } ?: 0f
    val stubWidth = side + textWidth
    val stem = 14f * density
    val foot = 8f * density
    val pad = 8f * density
    val width = ((stubWidth - side / 2 + pad) * 2).toInt()
    val height = (pad + side + stem + foot / 2 + 3 * density).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val axis = width / 2f
    val rect = RectF(axis - side / 2, pad, axis - side / 2 + stubWidth, pad + side)
    val footY = rect.bottom + stem - 3 * density + foot / 2
    paint.color = fill
    canvas.drawRect(axis - density, rect.bottom - density, axis + density, rect.bottom + stem, paint)
    paint.color = 0x40000000
    canvas.drawCircle(axis, footY, foot / 2 + 3 * density, paint)
    paint.color = fill
    canvas.drawCircle(axis, footY, foot / 2, paint)
    paint.setShadowLayer(7f * density, 0f, 6f * density, 0x59000000)
    canvas.drawRoundRect(rect, 11f * density, 11f * density, paint)
    paint.clearShadowLayer()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2f * density
    paint.color = Paper.face.copy(alpha = if (label == null) 0.5f else 1f).toArgb()
    val inner = RectF(rect).apply { inset(density, density) }
    canvas.drawRoundRect(inner, 10f * density, 10f * density, paint)
    val glyph = categoryIcon(category)
    val box = 20f * density
    canvas.save()
    canvas.translate(rect.left + (side - box) / 2, rect.centerY() - box / 2)
    canvas.scale(box / glyph.defaultWidth.value, box / glyph.defaultHeight.value)
    paint.color = ink
    glyph.root.drawInto(canvas, paint)
    canvas.restore()
    if (label != null) {
        val shown = android.text.TextUtils.ellipsize(label, android.text.TextPaint(text), textWidth - 12f * density, android.text.TextUtils.TruncateAt.END)
        val baseline = rect.centerY() - (text.ascent() + text.descent()) / 2
        canvas.drawText(shown, 0, shown.length, rect.left + side, baseline, text)
    }
    return bitmap
}

/** Стос до трьох квитків жанрів кластера з гніздом під число (88 dp, як у превʼю). */
internal fun stackBitmap(context: Context, categories: List<EventCategory>, canvasColor: Int, inkColor: Int, density: Float): Bitmap {
    val size = (88f * density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val shown = categories.ifEmpty { listOf(EventCategory.UNKNOWN) }.take(3)
    val tilts = floatArrayOf(-14f, 0f, 14f)
    val shifts = floatArrayOf(-10f, 0f, 10f)
    val center = size / 2f
    shown.forEachIndexed { index, category ->
        val slot = (index + (3 - shown.size) % 3).coerceAtMost(2)
        canvas.save()
        canvas.translate(center + shifts[index] * density, center)
        canvas.rotate(tilts[slot])
        val rect = RectF(-22f * density, -28f * density, 22f * density, 28f * density)
        paint.style = Paint.Style.FILL
        paint.color = genrePaint(category).toArgb()
        paint.setShadowLayer(7f * density, 0f, 6f * density, 0x59000000)
        canvas.drawRoundRect(rect, 10f * density, 10f * density, paint)
        paint.clearShadowLayer()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * density
        paint.color = Paper.face.copy(alpha = 0.5f).toArgb()
        canvas.drawRoundRect(RectF(rect).apply { inset(density, density) }, 9f * density, 9f * density, paint)
        canvas.restore()
    }
    paint.style = Paint.Style.FILL
    paint.color = canvasColor
    canvas.drawCircle(center, center, 20f * density, paint)
    paint.color = inkColor
    canvas.drawCircle(center, center, 17f * density, paint)
    return bitmap
}

private fun pinBitmap(context: Context, glyph: ImageVector, hue: Int, surface: Int, selected: Boolean, density: Float): Bitmap {
    val disc = (if (selected) 46f else 38f) * density
    val pointer = 9f * density
    val pad = 6f * density
    val width = (disc + pad * 2).toInt()
    val height = (disc + pointer + pad * 2).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.density = context.resources.displayMetrics.densityDpi
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val cx = width / 2f
    val cy = pad + disc / 2f
    val radius = disc / 2f
    paint.color = if (selected) hue else surface
    paint.setShadowLayer(5f * density, 0f, 2f * density, 0x40000000)
    canvas.drawPath(Path().apply {
        moveTo(cx - pointer * 0.6f, cy + radius - density)
        lineTo(cx, cy + radius + pointer)
        lineTo(cx + pointer * 0.6f, cy + radius - density)
        close()
    }, paint)
    canvas.drawCircle(cx, cy, radius, paint)
    paint.clearShadowLayer()
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2.5f * density
    paint.color = if (selected) surface else hue
    canvas.drawCircle(cx, cy, radius - paint.strokeWidth / 2f, paint)
    val size = (if (selected) 22f else 18f) * density
    canvas.save()
    canvas.translate(cx - size / 2f, cy - size / 2f)
    canvas.scale(size / glyph.defaultWidth.value, size / glyph.defaultHeight.value)
    paint.color = if (selected) surface else hue
    glyph.root.drawInto(canvas, paint)
    canvas.restore()
    return bitmap
}

/** Растеризує вектор для піна. Кожен підшлях малюємо як задумано: контурні гліфи заливати не можна. */
private fun VectorGroup.drawInto(canvas: Canvas, paint: Paint) {
    forEach { node: VectorNode ->
        when (node) {
            is VectorPath -> {
                if (node.stroke != null) {
                    paint.style = Paint.Style.STROKE
                    // Canvas уже масштабований під сітку гліфа, тож товщина лінії масштабується разом.
                    paint.strokeWidth = node.strokeLineWidth
                    paint.strokeCap = node.strokeLineCap.toAndroidCap()
                    paint.strokeJoin = node.strokeLineJoin.toAndroidJoin()
                } else {
                    paint.style = Paint.Style.FILL
                }
                val path = PathParser().addPathNodes(node.pathData).toPath().asAndroidPath()
                // Без even-odd внутрішні контури заливаються і гліф стає диском.
                if (node.pathFillType == PathFillType.EvenOdd) path.fillType = Path.FillType.EVEN_ODD
                canvas.drawPath(path, paint)
            }
            is VectorGroup -> node.drawInto(canvas, paint)
        }
    }
}

private fun StrokeCap.toAndroidCap() = when (this) {
    StrokeCap.Round -> Paint.Cap.ROUND
    StrokeCap.Square -> Paint.Cap.SQUARE
    else -> Paint.Cap.BUTT
}

private fun StrokeJoin.toAndroidJoin() = when (this) {
    StrokeJoin.Round -> Paint.Join.ROUND
    StrokeJoin.Bevel -> Paint.Join.BEVEL
    else -> Paint.Join.MITER
}
