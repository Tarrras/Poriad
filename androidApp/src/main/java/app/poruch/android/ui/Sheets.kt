package app.poruch.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Відповідайте через [PoruchSheetScope.close], щоб шторка виїхала, а не блимнула. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PoruchSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    /** null — `surface`; квитки з обличчям `surface` просять `canvas`, щоб їх було видно. */
    container: Color? = null,
    /** Кольоровий корінець угорі: ручка лежить на ньому, а колір ручки — друк на корінці. */
    band: Pair<Color, Color>? = null,
    content: @Composable ColumnScope.(PoruchSheetScope) -> Unit
) {
    val colors = Poruch.colors
    // Кожна шторка несе одне рішення, тому без напіввідкритого стану: він сховав би кнопку.
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val reducedMotion = Poruch.reducedMotion
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = modifier,
        sheetState = state,
        shape = Radius.sheet,
        containerColor = container ?: colors.surface,
        contentColor = colors.ink,
        scrimColor = (if (colors.dark) colors.canvas else colors.ink).copy(alpha = if (colors.dark) 0.62f else 0.32f),
        dragHandle = { SheetHandle(band) }
    ) {
        CompositionLocalProvider(LocalFieldSurface provides colors.surfaceMuted) {
            content(PoruchSheetScope(state, scope, reducedMotion, onDismiss))
        }
    }
}

/** Фон полів і чипів: шторка сама `surface`, і біле поле на ній зникає, тож [PoruchSheet] дає `surfaceMuted`. null — `surface`. */
internal val LocalFieldSurface = staticCompositionLocalOf<Color?> { null }

@Composable
private fun SheetHandle(band: Pair<Color, Color>?) {
    Box(
        Modifier.fillMaxWidth().then(if (band != null) Modifier.background(band.first) else Modifier)
            .padding(top = Spacing.md, bottom = Spacing.sm),
        contentAlignment = Alignment.Center
    ) {
        // `inkTertiary`, а не волосина: на `surface` волосина давала ≈1,3:1, ручку не було видно. 36 — як на iOS.
        Box(Modifier.width(36.dp).height(4.dp).background(band?.second?.copy(alpha = 0.5f) ?: Poruch.colors.inkTertiary, Radius.pill))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
class PoruchSheetScope internal constructor(
    private val state: SheetState,
    private val scope: CoroutineScope,
    private val reducedMotion: Boolean,
    private val onDismiss: () -> Unit
) {
    /** Виїжджає, потім повідомляє про закриття і виконує [then]. Без анімацій не чекає. */
    fun close(then: () -> Unit = {}) {
        if (reducedMotion) {
            onDismiss(); then(); return
        }
        scope.launch { state.hide() }.invokeOnCompletion {
            if (!state.isVisible) { onDismiss(); then() }
        }
    }

    /** Вміст виріс уже відкритої шторки: сама вона лишається на старій висоті. */
    fun expand() {
        scope.launch { state.expand() }
    }
}

@Composable
fun PoruchConfirmSheet(
    title: String,
    message: String,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    tone: Color? = null
) {
    val colors = Poruch.colors
    PoruchSheet(onDismiss) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(title, style = PoruchType.brandTitle2, color = colors.ink)
            Text(
                message, style = MaterialTheme.typography.bodyLarge, color = colors.inkSecondary,
                modifier = Modifier.padding(bottom = Spacing.sm)
            )
            PrimaryButton(confirmLabel, { sheet.close(onConfirm) }, Modifier.fillMaxWidth(), tone = tone)
            SecondaryButton(dismissLabel, { sheet.close() }, Modifier.fillMaxWidth())
        }
    }
}
