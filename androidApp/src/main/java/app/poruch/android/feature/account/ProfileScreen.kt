package app.poruch.android.feature.account

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.poruch.android.R
import app.poruch.android.feature.detail.LiveFace
import app.poruch.android.feature.detail.rememberImagePicker
import app.poruch.android.ui.*
import app.poruch.domain.AccountRules
import app.poruch.domain.CompanyRules
import app.poruch.domain.Profile
import app.poruch.domain.ProfileRules
import com.amplitude.android.sessionreplay.compose.ampBlock

// Профіль — пропуск людини (превʼю Profile); налаштування — окремий екран за шестірнею.

@Composable
fun ProfileScreen(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    val colors = Poruch.colors
    val screen = state.pass
    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).tabBarClearance()) {
            Row(
                Modifier.statusBarsPadding().padding(start = Spacing.page, end = Spacing.page, top = Spacing.xl),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    stringResource(R.string.profile), Modifier.weight(1f).semantics { heading() },
                    style = heavy(40f, 40f, -0.8f), color = colors.ink
                )
                ChromeButton(PoruchIcons.filters, stringResource(R.string.settings_title), { onIntent(ProfileIntent.OpenSettings) })
            }
            if (state.needsAge) Column(
                Modifier.padding(horizontal = Spacing.page).padding(top = Spacing.lg), verticalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                Text(stringResource(R.string.confirm_age_title), style = MaterialTheme.typography.titleSmall, color = colors.ink)
                AdultCheck(state.adult) { onIntent(ProfileIntent.SetAdult(it)) }
                PrimaryButton(
                    stringResource(R.string.auth_code_confirm), { onIntent(ProfileIntent.ConfirmAdult) }, Modifier.fillMaxWidth(),
                    enabled = state.adult, loading = state.mutating
                )
            }
            PassCard(state, onIntent, Modifier.padding(horizontal = 12.dp).padding(top = 22.dp))
            if (state.signedIn) PassTape(screen.pass, Modifier.padding(horizontal = 16.dp).padding(top = 24.dp))
            else PassGhosts(Modifier.padding(horizontal = 16.dp).padding(top = 26.dp))
            screen.organizer?.let { OrganizerCard(it, onIntent, Modifier.padding(horizontal = 12.dp).padding(top = 30.dp)) }
            if (state.signedIn) {
                PassStubs(screen.pass.stubs, onIntent, Modifier.padding(top = 34.dp))
                PassGenres(screen.pass, screen.nextGenre, onIntent, Modifier.padding(horizontal = 16.dp).padding(top = 34.dp))
                PassStamps(screen.pass, Modifier.padding(horizontal = 12.dp).padding(top = 34.dp))
            }
            Column(Modifier.padding(horizontal = 16.dp).padding(top = 30.dp).liveGroup()) {
                if (state.signedIn) {
                    PassRow(
                        PoruchIcons.bellActive, stringResource(R.string.follows_title), followsLine(state),
                        badge = state.newFollows.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.follows_new, it, it) }
                    ) { onIntent(ProfileIntent.OpenFollows) }
                    HairLine()
                }
                PassRow(PoruchIcons.pin, stringResource(R.string.places_title), stringResource(R.string.places_hint)) {
                    onIntent(ProfileIntent.OpenPlaces)
                }
                HairLine()
                PassRow(
                    PoruchIcons.games, stringResource(R.string.pass_row_interests),
                    state.interests.map { stringResource(categoryLabel(it)) }.joinToString(", ").ifEmpty { null }
                ) { onIntent(ProfileIntent.ShowInterests(true)) }
            }
        }
        StatusBarBand()
    }
    if (state.editing) state.profile?.let { EditProfileSheet(it, state, onIntent) }
    if (state.interestsOpen) InterestsSheet(state, onIntent)
}

/** «7 · «Плюс один», Jazz Bez і ще 5»; без підписок — що тут буде. */
@Composable
private fun followsLine(state: ProfileState): String {
    val follows = state.follows
    if (follows.isEmpty()) return stringResource(R.string.follows_hint)
    val names = follows.take(2).joinToString(", ") { it.name }
    val rest = follows.size - 2
    return "${follows.size} · " + if (rest > 0) stringResource(R.string.org_faces_more, names, rest) else names
}

@Composable
private fun PassRow(icon: ImageVector, title: String, hint: String?, badge: String? = null, onClick: () -> Unit) {
    val colors = Poruch.colors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).pressable(onClick = onClick).semantics(mergeDescendants = true) { }
            .padding(start = 16.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(icon, null, Modifier.size(24.dp), tint = colors.ink)
        Column(Modifier.weight(1f)) {
            Text(title, style = heavy(19f, 21f), color = colors.ink)
            hint?.let {
                Text(it, Modifier.padding(top = 2.dp), fontSize = 14.sp, lineHeight = 18.sp, color = colors.inkSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        badge?.let {
            Text(it, Modifier.background(Paper.hot, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 4.dp), style = heavy(13f), color = Paper.face)
        }
        Icon(PoruchIcons.chevronRight, null, Modifier.size(18.dp), tint = colors.inkTertiary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InterestsSheet(state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    val colors = Poruch.colors
    PoruchSheet({ onIntent(ProfileIntent.ShowInterests(false)) }) {
        Column(Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section), verticalArrangement = Arrangement.spacedBy(Spacing.lg)) {
            Text(stringResource(R.string.interests), Modifier.semantics { heading() }, style = heavy(28f), color = colors.ink)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                categories.forEach { category ->
                    PoruchChip(
                        stringResource(categoryLabel(category)), category in state.interests,
                        { onIntent(ProfileIntent.ToggleInterest(category)) }, dot = category
                    )
                }
            }
            GhostButton(stringResource(R.string.retake_quiz), { onIntent(ProfileIntent.TuneRecommendations) }, Modifier.offset(x = -Spacing.lg))
        }
    }
}

/** «Так вас бачать»: картка людини наживо з полів, як її побачать організатор і ті, хто йде разом. */
@Composable
private fun EditProfileSheet(profile: Profile, state: ProfileState, onIntent: (ProfileIntent) -> Unit) {
    val colors = Poruch.colors
    var name by rememberSaveable { mutableStateOf(profile.name) }
    var bio by rememberSaveable { mutableStateOf(profile.bio.orEmpty()) }
    var instagram by rememberSaveable { mutableStateOf(profile.instagram.orEmpty()) }
    val instagramValid = CompanyRules.isValidInstagram(CompanyRules.normalizeInstagram(instagram))
    var newPhoto by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    var removingPhoto by rememberSaveable { mutableStateOf(false) }
    val preview = remember(newPhoto) { newPhoto?.first?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
    val picker = rememberImagePicker(ProfileRules.AVATAR_SIDE) { bytes, mime -> newPhoto = bytes to mime; removingPhoto = false }
    val hasPhoto = preview != null || (profile.avatarUrl != null && !removingPhoto)
    PoruchSheet({ onIntent(ProfileIntent.ShowEdit(false)) }) { sheet ->
        Column(
            Modifier.padding(horizontal = Spacing.page).padding(bottom = Spacing.section).imePadding()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            Text(
                stringResource(R.string.pass_edit_title).uppercase(), Modifier.semantics { heading() },
                style = stubWord(13f, colors.inkTertiary).copy(letterSpacing = 1.sp)
            )
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(colors.surface)
                    .then(if (colors.dark) Modifier.border(1.dp, colors.hairline, RoundedCornerShape(20.dp)) else Modifier)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    // Повз LiveFace, тож ampBlock (Session Replay) ставимо тут.
                    if (preview != null) Image(preview, null, Modifier.size(56.dp).clip(CircleShape).ampBlock(), contentScale = ContentScale.Crop)
                    else LiveFace(name.ifBlank { "?" }, profile.avatarUrl.takeUnless { removingPhoto }, profile.userId, 56.dp)
                    if (picker.reading || state.mutating) CircularProgressIndicator(Modifier.size(56.dp), color = colors.brand)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(name.trim().ifEmpty { stringResource(R.string.pass_edit_name_placeholder) }, style = heavy(24f, 25f), color = colors.ink)
                    CompanyRules.normalizeInstagram(instagram).takeIf { it.isNotBlank() }?.let {
                        Text("@$it", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = colors.inkSecondary, maxLines = 1)
                    }
                    if (bio.isNotBlank()) Text(bio, fontSize = 14.sp, lineHeight = 18.sp, color = colors.inkSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                GhostButton(
                    stringResource(if (hasPhoto) R.string.profile_photo_change else R.string.profile_photo_add),
                    picker.open, Modifier.offset(x = -Spacing.lg), enabled = !state.mutating && !picker.reading
                )
                if (removingPhoto) GhostButton(stringResource(R.string.undo), { removingPhoto = false }, enabled = !state.mutating)
                else if (hasPhoto) GhostButton(
                    stringResource(R.string.profile_photo_remove),
                    { if (newPhoto != null) newPhoto = null else removingPhoto = true },
                    tone = colors.danger, enabled = !state.mutating
                )
            }
            if (picker.failed) Text(stringResource(R.string.photo_error), style = MaterialTheme.typography.bodySmall, color = colors.danger)
            LabelledField(
                stringResource(R.string.profile_name), name, { name = it.take(AccountRules.nameLength.last) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words)
            )
            LabelledField(
                stringResource(R.string.profile_bio), bio, { bio = it.take(ProfileRules.BIO_MAX) },
                singleLine = false, minLines = 1,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)
            )
            LabelledField(
                stringResource(R.string.instagram), instagram, { instagram = it.take(CompanyRules.INSTAGRAM_MAX + 40) },
                placeholder = stringResource(R.string.profile_edit_instagram_placeholder),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Uri)
            )
            if (!instagramValid) Text(stringResource(R.string.instagram_invalid), style = MaterialTheme.typography.bodySmall, color = colors.danger)
            state.editError?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = colors.danger) }
            Row(Modifier.padding(top = Spacing.xs), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(
                    stringResource(R.string.delete_account_cancel), { sheet.close() }, Modifier.weight(1f),
                    enabled = !state.mutating, container = colors.surface
                )
                PrimaryButton(
                    stringResource(R.string.profile_save),
                    { onIntent(ProfileIntent.SaveProfile(name, bio, newPhoto?.first, newPhoto?.second, removingPhoto, instagram)) },
                    Modifier.weight(1.35f), enabled = AccountRules.isName(name) && instagramValid && !state.mutating && !picker.reading,
                    loading = state.mutating, tone = colors.ink
                )
            }
        }
    }
}
