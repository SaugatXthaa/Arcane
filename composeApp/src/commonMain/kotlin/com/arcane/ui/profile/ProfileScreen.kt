package com.arcane.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arcane.core.i18n.I18n
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import com.arcane.ui.components.EmojiAvatar
import com.arcane.ui.components.LocalToast
import com.arcane.ui.components.PageHeader
import com.arcane.ui.components.SettingsRow
import com.arcane.ui.components.WebIcon

/**
 * Profile — "Make it yours", web /profile parity, a full-screen route.
 * Identity card (avatar · name · connection state · Connect pill), name
 * card with rounded-full input + Save, the 48-avatar picker (8 per row,
 * ring on selected), Language/Settings preference rows and the AniList
 * connect callout when no account is linked.
 */

@Composable
fun ProfileScreen(
    onBack: () -> Unit,
    onOpenSettings: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    var profile by remember { mutableStateOf(Settings.current) }
    var name by remember { mutableStateOf(profile.profileName) }
    var dirty by remember { mutableStateOf(false) }

    fun tr(key: String): String = I18n.t(profile.language, key)

    val connected = profile.anilistUserName.isNotEmpty() || profile.malUserName.isNotEmpty()
    val connectedName = profile.anilistUserName.ifEmpty { profile.malUserName }

    Column(
        Modifier
            .fillMaxSize()
            .background(arcane.bg)
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        PageHeader(title = tr("profile_title"), onBack = onBack)

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 40.dp)
                .padding(horizontal = 16.dp),
        ) {
            // ---- identity card ----
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                EmojiAvatar(profile.profileAvatar, size = 56.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        profile.profileName.ifEmpty { tr("profile_guest") },
                        color = arcane.text,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        if (connected) "${tr("profile_connected")}: $connectedName" else tr("profile_guest"),
                        color = arcane.text2,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    if (connected) tr("profile_connected") else tr("profile_anilist"),
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.bg)
                        .clickable { onOpenSettings("connections") }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }

            // ---- name card ----
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("\u270E", color = arcane.text2, fontSize = 12.sp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        tr("profile_name"),
                        color = arcane.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier
                            .weight(1f)
                            .height(40.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .border(1.dp, arcane.line, RoundedCornerShape(100.dp))
                            .background(arcane.bg)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = name,
                            onValueChange = {
                                name = it
                                dirty = true
                            },
                            singleLine = true,
                            textStyle = TextStyle(color = arcane.text, fontSize = 14.sp),
                            cursorBrush = Brush.verticalGradient(listOf(arcane.text, arcane.text)),
                            decorationBox = { inner ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (name.isEmpty()) {
                                        Text(tr("profile_guest"), color = arcane.text2, fontSize = 14.sp)
                                    }
                                    inner()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        tr("profile_save"),
                        color = arcane.bg,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .alpha(if (dirty) 1f else 0.5f)
                            .clip(RoundedCornerShape(100.dp))
                            .background(arcane.text)
                            .clickable(enabled = dirty) {
                                Settings.update {
                                    it.copy(profileName = name.trim().ifEmpty { tr("profile_guest") })
                                }
                                profile = Settings.current
                                dirty = false
                                toast.show("Saved")
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }

            // ---- avatar picker — 48 built-ins, 8 per row ----
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface)
                    .padding(16.dp),
            ) {
                Text(
                    tr("profile_avatar"),
                    color = arcane.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    val gap = 8.dp
                    val cell = ((maxWidth - gap * 7) / 8)
                    Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                        I18n.AVATAR_SET.chunked(8).forEach { rowIds ->
                            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                                rowIds.forEach { a ->
                                    val selected = profile.profileAvatar == a
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(CircleShape)
                                            .border(
                                                width = 2.dp,
                                                color = if (selected) arcane.text else Color.Transparent,
                                                shape = CircleShape,
                                            )
                                            .clickable {
                                                Settings.update { it.copy(profileAvatar = a) }
                                                profile = Settings.current
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        EmojiAvatar(a, size = cell - 4.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- preferences rows ----
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(arcane.surface),
            ) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.Transparent))
                SettingsRow(title = tr("settings_language"), onClick = { onOpenSettings("language") })
                Box(Modifier.fillMaxWidth().height(1.dp).background(arcane.line))
                SettingsRow(title = tr("settings_title"), onClick = { onOpenSettings("hub") })
            }

            // ---- AniList connect callout ----
            if (!connected) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(arcane.surface)
                        .padding(16.dp),
                ) {
                    Text(
                        tr("profile_anilist"),
                        color = arcane.text,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        tr("profile_anilist_desc"),
                        color = arcane.text2,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Box(
                        Modifier
                            .padding(top = 12.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(100.dp))
                            .background(arcane.brand)
                            .clickable { onOpenSettings("connections") }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            tr("profile_anilist"),
                            color = arcane.brandText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }
    }
}
