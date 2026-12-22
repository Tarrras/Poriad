package app.poruch.android.feature.onboarding

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.poruch.android.R
import app.poruch.android.ui.Poruch
import app.poruch.android.ui.heavy
import app.poruch.android.ui.pressable

// Живі сцени онбордингу з превʼю Onboarding: усе рухоме — разова пружина, «зменшити рух» показує підсумковий кадр.

@Composable
internal fun <T> live(spec: AnimationSpec<T>): AnimationSpec<T> = if (Poruch.reducedMotion) snap() else spec

internal fun <T> bouncy(bounce: Float = 0.25f) = spring<T>(dampingRatio = 1f - bounce, stiffness = Spring.StiffnessLow)


/** Тихий фон фарби на поверхні: `color-mix(фарба N%, surface)`. */
@Composable
internal fun tint(paint: Color, amount: Float): Color = paint.copy(alpha = amount).compositeOver(Poruch.colors.surface)

@Composable
internal fun BrandMark(size: Dp, modifier: Modifier = Modifier) = Image(
    painterResource(R.drawable.brand_mark), null, modifier.size(size).clip(RoundedCornerShape(size * 0.27f))
)

/** Кнопка чорнилом на всю ширину: «Почати», «Далі», «Увімкнути сповіщення». */
@Composable
internal fun InkButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null) {
    val colors = Poruch.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier.heightIn(min = 58.dp).clip(shape).background(colors.ink, shape).pressable(shape = shape, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically
    ) {
        icon?.let { Icon(it, null, Modifier.size(20.dp), tint = colors.canvas) }
        Text(text, style = heavy(21f), color = colors.canvas, maxLines = 2, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = if (icon == null) 12.dp else 0.dp))
    }
}

/** Тиха кнопка під чорнильною: «Пропустити», «Не зараз». */
@Composable
internal fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().heightIn(min = 48.dp).pressable(onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, style = heavy(18f), color = Poruch.colors.inkSecondary)
    }
}
