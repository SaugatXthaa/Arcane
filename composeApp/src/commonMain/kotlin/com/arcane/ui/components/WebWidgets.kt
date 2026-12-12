package com.arcane.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import coil3.compose.AsyncImage
import com.arcane.core.i18n.I18n
import com.arcane.core.store.ListStatus
import com.arcane.core.store.Settings
import com.arcane.core.theme.LocalArcaneColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer


/** K/N-safe decimal formatter — "%.Nf".format() has no common overload here. */
fun dec(value: Double, digits: Int): String {
    if (digits <= 0) return value.toLong().toString()
    val m = if (digits == 1) 10L else 100L
    val r = kotlin.math.round(value * m).toLong()
    val ip = r / m
    val fp = r % m
    return "$ip." + fp.toString().padStart(digits, '0')
}

/* ================= toast ================= */

/** Global toast — web glass-toast (2600 ms auto-dismiss). */
class ToastController {
    var msg by mutableStateOf<String?>(null)
        private set
    private var seq = 0

    fun show(message: String) {
        msg = message
        seq++
        val mine = seq
    }

    internal fun clear() {
        msg = null
    }

    internal fun autoDismiss(current: Int) {
        // handled in host
    }
}

@Composable
fun BoxScope.ToastHost(controller: ToastController) {
    val arcane = LocalArcaneColors.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(controller.msg) {
        val m = controller.msg ?: return@LaunchedEffect
        delay(2600)
        if (controller.msg == m) controller.clear()
    }
    AnimatedVisibility(
        visible = controller.msg != null,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 3 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 3 }),
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        Box(
            Modifier
                .padding(bottom = 88.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (arcane.isDark) Color(0xD2323232) else Color(0xD2EDEDED))
                .border(0.5.dp, arcane.line, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(
                controller.msg.orEmpty(),
                color = arcane.text,
                fontSize = 13.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Helper hook — show via LocalToast. */
val LocalToast = staticCompositionLocalOf<ToastController> { ToastController() }

@Composable
fun rememberToast(): ToastController = LocalToast.current

/* ================= chips & pills ================= */

/** Glass chip — inactive #767680 24%, active = brand-inverted (glass-chip-active).
 *  Floating pill sizing: 14sp text with 14×9dp padding (~36dp tall). */
@Composable
fun WebChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Text(
        label,
        color = if (active) arcane.chipText else arcane.text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) arcane.chipSelectedBg else arcane.chipBg.copy(alpha = 0.24f))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

/** PillButton — primary bg-txt/text-bg, secondary glass-btn. */
@Composable
fun PillButton(
    label: String,
    primary: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    Text(
        label,
        color = if (primary) arcane.brandText else arcane.text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(100.dp))
            .background(
                when {
                    primary -> arcane.brand
                    else -> arcane.chipBg.copy(alpha = 0.24f)
                }
            )
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/* ================= settings primitives ================= */

/** Toggle — web 11×6 pill, ON bg-txt + knob bg-bg. */
@Composable
fun WebToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val arcane = LocalArcaneColors.current
    Box(
        Modifier
            .width(44.dp)
            .height(24.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(if (checked) arcane.brand else arcane.surface2)
            .border(0.5.dp, if (checked) Color.Transparent else arcane.line, RoundedCornerShape(100.dp))
            .clickable { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .padding(start = if (checked) 22.dp else 2.dp)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) arcane.bg else arcane.text),
        )
    }
}

/** SettingsRow — title 15px / summary 12px txt2 / trailing control or chevron. */
@Composable
fun SettingsRow(
    title: String,
    summary: String? = null,
    danger: Boolean = false,
    onClick: (() -> Unit)? = null,
    right: (@Composable RowScope.() -> Unit)? = null,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (danger) Color(0xFFEF4444) else arcane.text,
                fontSize = 15.sp,
            )
            if (summary != null) {
                Text(summary, color = arcane.text2, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
            }
        }
        right?.invoke(this)
        if (onClick != null && right == null) {
            Spacer(Modifier.width(6.dp))
            WebIcon("chevron-left", size = 18.dp, color = arcane.text2, modifier = Modifier.graphicsLayer(rotationZ = 180f))
        }
    }
}

/** SectionLabel — 13px caption above setting groups. */
@Composable
fun SectionLabel(text: String) {
    val arcane = LocalArcaneColors.current
    Text(text, color = arcane.text2, fontSize = 13.sp, modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 8.dp))
}

/** Card group container for setting rows (web rounded-2xl bg-surface). */
@Composable
fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    val arcane = LocalArcaneColors.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(arcane.surface)
            .padding(vertical = 4.dp),
        content = content,
    )
}

/** Dropdown select rendered as an inline picker sheet row set (web native select). */
@Composable
fun SelectRow(
    label: String,
    options: List<String>,
    selected: String,
    summary: String? = null,
    onSelect: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    var open by remember { mutableStateOf(false) }
    SettingsRow(
        title = label,
        summary = summary,
        onClick = { open = true },
        right = {
            Text(
                selected,
                color = arcane.text2,
                fontSize = 13.sp,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(arcane.chipBg.copy(alpha = 0.24f)).padding(horizontal = 10.dp, vertical = 6.dp),
            )
        },
    )
    if (open) {
        WebBottomSheet(visible = true, onDismiss = { open = false }, title = label) {
            options.forEach { opt ->
                Row(
                    Modifier.fillMaxWidth().clickable { onSelect(opt); open = false }.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(opt, color = arcane.text, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    if (opt == selected) WebIcon("check", size = 18.dp, color = arcane.text)
                }
            }
        }
    }
}

/* ================= page header ================= */

/** PageHeader — sticky glass bar, back chevron, title (web ui.tsx). */
@Composable
fun PageHeader(
    title: String,
    onBack: () -> Unit,
    right: (@Composable () -> Unit)? = null,
) {
    val arcane = LocalArcaneColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(arcane.bg.copy(alpha = 0.9f))
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable { onBack() },
            contentAlignment = Alignment.Center,
        ) {
            WebIcon("chevron-left", size = 28.dp, color = arcane.text)
        }
        Text(title, color = arcane.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        right?.invoke()
    }
}

/* ================= bottom sheet & dialog ================= */

/** WebBottomSheet — glass sheet, drag handle, title, close, max-h body. Window-level (Dialog). */
@Composable
fun WebBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val arcane = LocalArcaneColors.current
    if (!visible) return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        // usePlatformDefaultWidth=false → the sheet spans the FULL width and
        // docks to the bottom edge exactly like the web (<dialog> panel)
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x8A000000))
                .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
        ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(if (arcane.isDark) Color(0xD21C1C1C) else Color(0xD2FAFAFA))
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(top = 10.dp, bottom = 16.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(arcane.text2.copy(alpha = 0.6f)))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (title != null) {
                    Text(title, color = arcane.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                } else Spacer(Modifier.weight(1f))
                Box(Modifier.size(32.dp).clip(CircleShape).clickable { onDismiss() }, contentAlignment = Alignment.Center) {
                    WebIcon("x", size = 20.dp, color = arcane.text)
                }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = content)
        }
        }
    }
}

/** WebConfirmDialog — glass dialog with Cancel/Confirm pills. Window-level (Dialog). */
@Composable
fun WebConfirmDialog(
    visible: Boolean,
    title: String,
    body: String,
    confirmLabel: String = "Confirm",
    cancelLabel: String = "Cancel",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val arcane = LocalArcaneColors.current
    if (!visible) return
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = true,
            usePlatformDefaultWidth = false,
        ),
    ) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x8A000000))
            .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(arcane.surface)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(20.dp),
        ) {
            Text(title, color = arcane.text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text(body, color = arcane.text2, fontSize = 14.sp, lineHeight = 20.sp)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    cancelLabel, color = arcane.text, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(100.dp)).clickable { onDismiss() }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    confirmLabel, color = arcane.brandText, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(100.dp)).background(arcane.brand).clickable { onConfirm() }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }
    }
    }
}

/* ================= avatars ================= */

/**
 * Status-bar aware top clearance for the tab screens that draw their own
 * page header (manga / schedule / downloads / comic detail). The old fixed
 * `top = 58.dp` let content slide UNDER the status bar on tall-notch phones
 * — the user reported it as "tabs are not fitting properly, showing above
 * of the top side". Now: status inset + the same design offset.
 */
@Composable
fun statusHeaderTop(): androidx.compose.ui.unit.Dp {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val status = androidx.compose.foundation.layout.WindowInsets.statusBars
        .getTop(density).let { with(density) { it.toDp() } }
    return status + 58.dp
}

/**
 * Title level used by every tab screen that draws its own big page title
 * (Manga / Schedule / Downloads). The user asked for those tabs to line up
 * with Home and Library: Library's PageHeader starts its 30sp title at
 * status inset + 14.dp — this returns exactly that baseline, so all six
 * tabs open their first content on the same horizontal level.
 */
@Composable
fun statusTitleTop(): androidx.compose.ui.unit.Dp {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val status = androidx.compose.foundation.layout.WindowInsets.statusBars
        .getTop(density).let { with(density) { it.toDp() } }
    return status + 14.dp
}

/** Round cover avatar with letter fallback (web CoverAvatar). */
@Composable
fun CoverAvatar(url: String, size: Dp = 36.dp, onClick: (() -> Unit)? = null) {
    val arcane = LocalArcaneColors.current
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        Modifier.size(size).clip(CircleShape).background(arcane.surface2)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotEmpty() && !failed) {
            AsyncImage(
                url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onError = { failed = true },
            )
        } else {
            Text("A", color = arcane.text2, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Emoji avatar circle with the web gradient set (profile avatars). */
@Composable
fun EmojiAvatar(avatarId: String, size: Dp = 56.dp, label: String? = null) {
    val idx = I18n.avatarIndex(avatarId)
    val (start, end) = I18n.avatarColors(idx)
    Box(
        Modifier.size(size).clip(CircleShape).background(
            Brush.linearGradient(listOf(Color(start), Color(end)))
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(I18n.avatarEmoji(avatarId), fontSize = (size.value / 2).sp)
        if (label != null) {
            Text(label, fontSize = 9.sp, color = Color.White, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp))
        }
    }
}

/* ================= scroll hide ================= */

/** Scroll-hide state shared by the top bar / chip bar / bottom nav (web thresholds). */
class ScrollHideState {
    var hidden by mutableStateOf(false)
}

@Composable
fun rememberScrollHide(state: LazyListState): ScrollHideState {
    val s = remember { ScrollHideState() }
    var last by remember { mutableStateOf(0) }
    LaunchedEffect(state) {
        snapshotFlow { state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset }.collect { (_, off) ->
            val delta = off - last
            last = off
            val atTop = state.firstVisibleItemIndex == 0 && off <= 120
            if (delta > 6 && !atTop) s.hidden = true
            else if (delta < -4 || atTop) s.hidden = false
        }
    }
    return s
}

@Composable
fun rememberScrollHide(offsetProvider: () -> Int): ScrollHideState {
    val s = remember { ScrollHideState() }
    var last by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        snapshotFlow { offsetProvider() }.collect { v ->
            val delta = v - last
            last = v
            if (delta > 6 && v > 120) s.hidden = true
            else if (delta < -4 || v <= 120) s.hidden = false
        }
    }
    return s
}

/* ================= top bar ================= */

data class NotifItem(
    val mediaId: Int,
    val cover: String,
    val title: String,
    val ep: Int,
    val airingAt: Long,
)

/** Web TopBar — logo + search pill (desktop) + mobile search & mic + bell. Hide-on-scroll. */
@Composable
fun WebTopBar(
    visible: Boolean,
    onOpenSearch: () -> Unit,
    onOpenVoice: () -> Unit,
    onLogoTap: () -> Unit = {},
) {
    val arcane = LocalArcaneColors.current
    val toast = LocalToast.current
    val offset by animateFloatAsState(
        targetValue = if (visible) 0f else -1.2f,
        animationSpec = tween(280),
        label = "topbar",
    )
    var notifs by remember { mutableStateOf<List<NotifItem>>(emptyList()) }
    var seenKeys by remember { mutableStateOf(setOf<String>()) }
    var bellOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        // unseen set persisted in Kv (web kv.notifSeen)
        seenKeys = (com.arcane.core.store.Kv.get("notifSeen") ?: "{}").let {
            runCatching {
                com.arcane.core.store.DataStore.json.decodeFromString<Map<String, Long>>(
                    kotlinx.serialization.builtins.MapSerializer(
                        String.serializer(),
                        Long.serializer(),
                    ),
                    it,
                )
            }.getOrDefault(emptyMap()).keys
        }
        // next airing for watching/plan entries (first 10)
        val entries = com.arcane.core.store.Lists.all()
            .filter { ListStatus.normalize(it.status) == "watching" || ListStatus.normalize(it.status) == "plan" }
            .take(10)
        val out = mutableListOf<NotifItem>()
        for (e in entries) {
            val na = com.arcane.data.anilist.nextAiringFor(e.mediaId) ?: continue
            out.add(NotifItem(e.mediaId, e.cover, e.title, na.episode, na.airingAt))
            if (out.size >= 8) break
        }
        notifs = out
    }

    val unseen = notifs.count { "${it.mediaId}:${it.ep}" !in seenKeys }

    // web TopBar responsive split: < 640px renders logo + search ICON + bell
    // (MobileSearch); ≥ 640px renders logo + search pill + mic + bell (SearchBox)
    androidx.compose.foundation.layout.BoxWithConstraints {
        val isPhone = maxWidth < 640.dp
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { translationY = offset * size.height }
            // the bar paints the STATUS-BAR strip too (web safe-area-inset-top)
            .background(if (arcane.isDark) Color(0xB80A0A0A) else Color(0xBCFFFFFF))
            .windowInsetsPadding(WindowInsets.statusBars),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // logo — MeeTube-style circular glass pill wrapping the brand mark.
            // Tap = fast scroll back to the top of the feed (YouTube logo parity).
            Row(
                Modifier.clickable { onLogoTap() }.padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape)
                        .background(if (arcane.isDark) Color(0x2EFFFFFF) else Color(0x14000000))
                        .border(0.5.dp, arcane.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(width = 30.dp, height = 22.dp).clip(RoundedCornerShape(6.dp)).background(arcane.brand),
                        contentAlignment = Alignment.Center,
                    ) {
                        WebIcon("play", size = 14.dp, color = arcane.brandText, filled = true)
                    }
                }
                Spacer(Modifier.width(6.dp))
                Text("ARCANE", color = arcane.text, fontSize = 20.sp, fontWeight = FontWeight.Medium)
            }
            if (isPhone) {
                Spacer(Modifier.weight(1f))
                // mobile search icon (web MobileSearch: p-2 + 22px glyph)
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { onOpenSearch() }, contentAlignment = Alignment.Center) {
                    WebIcon("search", size = 22.dp, color = arcane.text)
                }
            } else {
                Spacer(Modifier.weight(1f))
                // search pill (opens full-screen search like mobile web)
                Row(
                    Modifier
                        .height(42.dp)
                        .weight(1.2f, fill = false)
                        .clip(RoundedCornerShape(100.dp))
                        .background(arcane.chipBg.copy(alpha = 0.24f))
                        .clickable { onOpenSearch() }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WebIcon("search", size = 18.dp, color = arcane.text2)
                    Spacer(Modifier.width(8.dp))
                    Text("Search anime", color = arcane.text2, fontSize = 15.sp, maxLines = 1)
                }
                Spacer(Modifier.weight(1f))
                // mic (web SearchBox: Mic size=18)
                Box(Modifier.size(40.dp).clip(CircleShape).clickable { onOpenVoice() }, contentAlignment = Alignment.Center) {
                    WebIcon("mic", size = 18.dp, color = arcane.text)
                }
            }
            // bell (web NotificationsBell: p-2 + 22px glyph)
            Box(Modifier.size(40.dp).clip(CircleShape).clickable { bellOpen = !bellOpen }, contentAlignment = Alignment.Center) {
                WebIcon("bell", size = 22.dp, color = arcane.text)
                if (unseen > 0) {
                    Text(
                        unseen.toString(),
                        color = arcane.bg,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.TopEnd).clip(CircleShape).background(arcane.red).padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
        }

        // notifications dropdown
        if (bellOpen) {
            Box(Modifier.fillMaxWidth().background(arcane.bg.copy(alpha = 0.98f)).border(0.5.dp, arcane.line, RoundedCornerShape(12.dp)).padding(8.dp)) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Notifications", color = arcane.text, fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        Text(
                            "Mark all as read",
                            color = arcane.text2,
                            fontSize = 12.sp,
                            modifier = Modifier.clickable {
                                val seen = notifs.associate { "${it.mediaId}:${it.ep}" to com.arcane.core.store.nowMs() }
                                val merged = (com.arcane.core.store.Kv.get("notifSeen") ?: "{}").let {
                                    runCatching {
                                        com.arcane.core.store.DataStore.json.decodeFromString<Map<String, Long>>(
                                            kotlinx.serialization.builtins.MapSerializer(
                                                String.serializer(),
                                                Long.serializer(),
                                            ),
                                            it,
                                        )
                                    }.getOrDefault(emptyMap())
                                } + seen
                                com.arcane.core.store.Kv.put(
                                    "notifSeen",
                                    com.arcane.core.store.DataStore.json.encodeToString(
                                        kotlinx.serialization.builtins.MapSerializer(
                                            String.serializer(),
                                            Long.serializer(),
                                        ),
                                        merged,
                                    ),
                                )
                                seenKeys = merged.keys
                                toast.show("Marked all as read")
                            },
                        )
                    }
                    if (notifs.isEmpty()) {
                        Text(
                            "New episode alerts for anime in your list will appear here.",
                            color = arcane.text2,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    } else {
                        notifs.forEach { n ->
                            val key = "${n.mediaId}:${n.ep}"
                            val secsLeft = n.airingAt - com.arcane.core.store.nowMs() / 1000
                            val cd = when {
                                secsLeft <= 0 -> "now"
                                secsLeft < 3600 -> "${maxOf(1, secsLeft / 60)}m"
                                secsLeft < 86400 -> "${secsLeft / 3600}h ${maxOf(0, (secsLeft % 3600) / 60)}m"
                                else -> "${secsLeft / 86400}d ${(secsLeft % 86400) / 3600}h"
                            }
                            val msg = if (secsLeft <= 0) "Episode ${n.ep} is airing now" else "Episode ${n.ep} airs in $cd"
                            Row(
                                Modifier.fillMaxWidth().clickable { bellOpen = false }.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CoverAvatar(n.cover, size = 40.dp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(n.title, color = arcane.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(msg, color = arcane.text2, fontSize = 11.sp)
                                }
                                if (key !in seenKeys) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(arcane.red))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

/* ================= bottom nav ================= */

/** Web bottom nav tabs — default order & hrefs (navTabs setting can reorder). */
data class NavTabDef(val id: String, val href: String, val labelKey: String, val icon: String)

val DEFAULT_NAV_TABS = listOf(
    NavTabDef("home", "/", "nav_home", "house"),
    NavTabDef("manga", "/manga", "nav_manga", "book-open"),
    NavTabDef("schedule", "/schedule", "nav_schedule", "calendar"),
    NavTabDef("library", "/library", "nav_library", "library"),
    NavTabDef("downloads", "/downloads", "nav_downloads", "download"),
    NavTabDef("you", "/settings", "nav_you", "user-round"),
)

/** Floating glass capsule bottom nav — active lens red-tinted (web BottomNav). */
@Composable
fun WebBottomNav(
    modifier: Modifier = Modifier,
    currentId: String,
    visible: Boolean,
    onSelect: (String) -> Unit,
) {
    val arcane = LocalArcaneColors.current
    val settings = Settings.current
    val tabs = run {
        val ordered = if (settings.navTabs.isNotEmpty()) {
            // map the stored order, then append any tabs the stored list predates
            // (v3.33: "my-list" became "library") so a rename can't hide a tab
            settings.navTabs.mapNotNull { href -> DEFAULT_NAV_TABS.firstOrNull { it.href == href } } +
                DEFAULT_NAV_TABS.filter { it.href !in settings.navTabs }
        } else DEFAULT_NAV_TABS
        ordered
    }
    val offset by animateFloatAsState(
        targetValue = if (visible) 0f else 1.5f,
        animationSpec = tween(300),
        label = "nav",
    )
    // SYSTEM-NAV SAFE (B-03): lift the floating pill above the system navigation
    // bar. The app runs edge-to-edge (enableEdgeToEdge) and only handled the
    // status-bar inset, so on 3-button-nav devices (and the iOS home indicator)
    // the system bar drew straight over the nav labels. navigationBarsPadding()
    // resolves to the bottom system inset on Android and the home indicator on
    // iOS; it is 0 where no bottom inset exists, so web-parity layout is kept.
    Box(modifier.navigationBarsPadding().fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier
                .graphicsLayer { translationY = offset * 84.dp.toPx() }
                .padding(bottom = 12.dp)
                .fillMaxWidth(0.96f)
                .height(56.dp)
                .clip(RoundedCornerShape(100.dp))
                .background(if (arcane.isDark) Color(0xAD161616) else Color(0xA8F5F5F5))
                .border(0.5.dp, arcane.line, RoundedCornerShape(100.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { t ->
                val active = currentId == t.id
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (active) Brush.radialGradient(
                                listOf(Color(0x57FF0028), Color(0x1FFF0028), Color.Transparent)
                            ) else androidx.compose.ui.graphics.SolidColor(Color.Transparent)
                        )
                        .clickable { onSelect(t.id) },
                    contentAlignment = Alignment.Center,
                ) {
                    // WEB PARITY: icon (21dp, stroke 2.5 active) with the text
                    // label under it — web BottomNav renders both; the icon-only
                    // variant was a parity break.
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        WebIcon(
                            t.icon,
                            size = 21.dp,
                            color = if (active) arcane.red else arcane.text.copy(alpha = 0.8f),
                            strokeWidth = if (active) 2.5.dp else 2.dp,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            I18n.t(settings.language, t.labelKey),
                            color = if (active) arcane.red else arcane.text.copy(alpha = 0.7f),
                            fontSize = 10.sp,
                            lineHeight = 10.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
