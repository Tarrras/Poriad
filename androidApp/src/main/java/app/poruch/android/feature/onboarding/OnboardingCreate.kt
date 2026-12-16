package app.poruch.android.feature.onboarding

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.ui.PoruchType
import app.poruch.android.ui.Corner
import app.poruch.android.ui.GenreTag
import app.poruch.android.ui.Motion
import app.poruch.android.ui.PanelTone
import app.poruch.android.ui.Paper
import app.poruch.android.ui.paperDrop
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.PoruchIcons
import app.poruch.android.ui.TicketShape
import app.poruch.android.ui.genrePaint
import app.poruch.android.ui.genrePrint
import app.poruch.android.ui.heavy
import app.poruch.android.ui.panelColors
import app.poruch.android.ui.pressable
import app.poruch.domain.EventCategory
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import app.poruch.android.ui.perforation

/** «Почнімо з малого»: квиток першої зустрічі слухається місць, адреси й схвалення під ним. */
private val FIRST_MEET_SHAPE = TicketShape(96.dp, radius = Corner.ticketLarge, notch = 9.dp)

@Composable
internal fun FirstMeetTicket(category: EventCategory, label: String, genre: String, seats: Int, hidden: Boolean, approve: Boolean) {
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val blur by animateDpAsState(if (hidden) 5.dp else 0.dp, live(tween(400)), label = "address-blur")
    val badge by animateFloatAsState(if (approve) 1f else 0f, live(tween(450, easing = Motion.springy)), label = "badge")
    val shape = FIRST_MEET_SHAPE
    // Неопукла форма: `.shadow` до API 29 її не малює.
    Row(Modifier.fillMaxWidth().heightIn(min = 150.dp).height(IntrinsicSize.Min).paperDrop(shape).clip(shape).background(Paper.face).clearAndSetSemantics { }) {
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                GenreTag(genre, paint, print, size = 11f)
                Text(stringResource(R.string.onboarding_small_when), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Paper.printSoft)
            }
            Text(label, style = heavy(25f, 23.75f, -0.25f), color = Paper.print, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                repeat(seats) { index ->
                    key(index) {
                        var shown by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) { shown = true }
                        val pop by animateFloatAsState(if (shown) 1f else 0f, live(tween(350, delayMillis = index * 40, easing = Motion.springy)), label = "seat")
                        Box(
                            Modifier.size(12.dp, 16.dp).graphicsLayer { scaleX = pop; scaleY = pop; alpha = pop.coerceIn(0f, 1f) }
                                .border(2.dp, paint, RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
            // На великому шрифті стискається розмита адреса, а «після запису» лишається цілим.
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.onboarding_small_address), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Paper.note,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.weight(1f, fill = false).graphicsLayer {
                        val r = blur.toPx()
                        renderEffect = if (r > 0f) BlurEffect(r, r, TileMode.Decal) else null
                        alpha = if (hidden) 0.7f else 1f
                    }
                )
                Text(
                    stringResource(R.string.onboarding_small_after), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Paper.printSoft,
                    maxLines = 1, softWrap = false, modifier = Modifier.graphicsLayer { alpha = if (hidden) 1f else 0f }
                )
            }
        }
        Box(
            Modifier.width(96.dp).fillMaxHeight().background(paint).perforation(Paper.face, 0.dp, across = true, inset = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("$seats", style = heavy(34f), color = print)
            Text(
                stringResource(R.string.onboarding_small_badge).uppercase(), style = heavy(11f, 11f, 0.44f), color = Paper.face, maxLines = 1,
                modifier = Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 12.dp).fillMaxWidth()
                    .graphicsLayer { alpha = badge.coerceIn(0f, 1f); translationY = (1f - badge) * 10.dp.toPx(); scaleX = 0.8f + 0.2f * badge; scaleY = scaleX }
                    .background(Paper.print, RoundedCornerShape(7.dp)).padding(top = 5.dp, bottom = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

/** Рядок-перемикач під лінією, як налаштування на квитку. */
@Composable
internal fun LineSwitch(title: String, on: Boolean, onToggle: () -> Unit) {
    val colors = Poruch.colors
    val knob by animateFloatAsState(if (on) 1f else 0f, live(tween(350, easing = Motion.springy)), label = "switch")
    val track by animateColorAsState(if (on) Paper.switchOn else colors.hairline, live(tween(250)), label = "switch-track")
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(top = 8.dp)
            .drawWithContent { drawContent(); drawLine(colors.hairline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }
            .semantics { selected = on }
            .pressable(role = Role.Switch, pressedScale = 1f, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = colors.ink, modifier = Modifier.weight(1f))
        Box(Modifier.size(52.dp, 32.dp).drawBehind { drawRoundRect(track, cornerRadius = CornerRadius(16.dp.toPx())) }.padding(3.dp)) {
            Box(
                Modifier.offset { IntOffset((20.dp.toPx() * knob).roundToInt(), 0) }.size(26.dp).shadow(2.dp, CircleShape).background(Paper.face, CircleShape)
            )
        }
    }
}

/** Дати серії: стільки квитків, скільки разів зустрінетесь. */
@Composable
internal fun SeriesDates(category: EventCategory, count: Int, every: Int) {
    val paint = genrePaint(category)
    val print = genrePrint(category)
    val weekday = remember { DateTimeFormatter.ofPattern("EE", Locale.forLanguageTag("uk")) }
    val day = remember { DateTimeFormatter.ofPattern("dd.MM") }
    val friday = remember { LocalDate.now().with(TemporalAdjusters.next(DayOfWeek.FRIDAY)) }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp).clearAndSetSemantics { }, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (0 until SERIES_MAX).chunked(6).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { index ->
                    val on = index < count
                    val date = friday.plusDays(index.toLong() * (if (on) every else 7))
                    val shown by animateFloatAsState(
                        if (on) 1f else 0f, live(tween(500, delayMillis = index * 35, easing = Motion.springy)), label = "date"
                    )
                    val shape = TicketShape(32.dp, vertical = true, radius = 9.dp, notch = 5.dp)
                    Column(
                        Modifier.weight(1f).height(50.dp).graphicsLayer {
                            alpha = shown.coerceIn(0f, 1f)
                            scaleX = 0.6f + 0.4f * shown; scaleY = scaleX
                            translationY = (1f - shown) * 16.dp.toPx()
                            rotationZ = if (index % 2 == 0) -2f * shown else 2f * shown
                        }.paperDrop(shape, 3.dp).clip(shape).background(Paper.face)
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(18.dp).background(paint).perforation(Paper.face, 0.dp, across = false, fromEnd = true, inset = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(date.format(weekday).uppercase(), style = heavy(11f), color = print, maxLines = 1)
                        }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(date.format(day), style = heavy(17f), color = Paper.print, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

private const val SERIES_MAX = 12

/** Інструмент: іконка й одне речення, що бере на себе «Поряд». */
@Composable
internal fun ToolRow(icon: ImageVector, text: String, tint: Color, modifier: Modifier = Modifier) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 52.dp).background(colors.surface, shape).border(1.dp, colors.hairline, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = tint)
        Text(text, style = PoruchType.label, color = colors.ink)
    }
}

/** Анонс з Instagram друкується в квиток «Поряд»: пост відступає, квиток вилітає праворуч. Дотик — ще раз. */
@Composable
internal fun AnnouncePrint(
    category: EventCategory, post: String, title: String, time: String, place: String, printed: Boolean, onReplay: () -> Unit
) {
    val colors = Poruch.colors
    val print by animateFloatAsState(if (printed) 1f else 0f, live(tween(700, easing = Motion.springy)), label = "print")
    val back by animateFloatAsState(if (printed) 1f else 0f, live(tween(600, easing = Motion.ease)), label = "post")
    Box(Modifier.fillMaxWidth().padding(top = 16.dp).height(178.dp).clearAndSetSemantics { }.pressable(role = null, pressedScale = 1f, onClick = onReplay)) {
        val postShape = RoundedCornerShape(18.dp)
        Column(
            Modifier.size(150.dp, 170.dp).graphicsLayer {
                translationX = -12.dp.toPx() * back; scaleX = 1f - 0.1f * back; scaleY = scaleX; rotationZ = -3f * back; alpha = 1f - 0.45f * back
            }.clip(postShape).background(colors.surface).border(1.dp, colors.hairline, postShape)
        ) {
            Box(
                Modifier.fillMaxWidth().height(78.dp).background(
                    Brush.linearGradient(listOf(genrePaint(EventCategory.ART), panelColors(PanelTone.Yellow).fill, genrePaint(EventCategory.MUSIC)))
                )
            )
            Text(post, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, color = colors.inkSecondary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp))
        }
        Icon(
            PoruchIcons.arrowRight, null, Modifier.offset(x = 158.dp, y = 72.dp).size(24.dp).graphicsLayer { alpha = back },
            tint = colors.inkSecondary
        )
        val shape = TicketShape(104.dp, vertical = true, radius = Corner.ticket, notch = 7.dp)
        Column(
            Modifier.align(Alignment.TopEnd).padding(top = 12.dp).size(160.dp, 150.dp).graphicsLayer {
                translationX = -90.dp.toPx() * (1f - print); scaleX = 0.7f + 0.3f * print; scaleY = scaleX
                rotationZ = -8f * (1f - print); alpha = print.coerceIn(0f, 1f)
            }.paperDrop(shape).clip(shape).background(Paper.face)
        ) {
            Box(
                Modifier.fillMaxWidth().height(46.dp).background(genrePaint(category))
                    .perforation(Paper.face, 0.dp, across = false, fromEnd = true).padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) { Text(time.uppercase(), style = heavy(13f, 13f, 0.78f), color = genrePrint(category), maxLines = 1) }
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = heavy(21f, 20f), color = Paper.print, maxLines = 2)
                Text(place, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Medium, color = Paper.note, maxLines = 1)
            }
        }
    }
}
