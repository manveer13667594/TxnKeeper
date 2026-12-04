package com.manu.txnkeeper

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SystemUpdate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.filled.ImportExport
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Lock
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.manu.manudesignsystem.components.ManuDialog
import com.manu.txnkeeper.ads.AdFreePass
import com.manu.txnkeeper.data.local.AccountSummary
import com.manu.txnkeeper.data.local.TransactionDao
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.manu.manudesignsystem.components.ManuCard
import com.manu.manudesignsystem.components.ManuScaffold
import com.manu.manudesignsystem.components.ManuTextField
import com.manu.manudesignsystem.components.ManuTopBar

/*
 * The Profile page and the profile card that sits beside the ⋮ menu. Everything here is built
 * from the same ManuDesignSystem pieces as the rest of the app.
 */

/**
 * How far from the screen's right edge the card stops, so it ends just before the ⋮ menu. The menu is
 * drawn by the library, so its width is a guess (its widest row is "Export & import"). If the card
 * overlaps the menu on a phone, make [MENU_WIDTH_GUESS] bigger; if there is a gap, make it smaller.
 */
private val MENU_EDGE = 29.dp
private val MENU_WIDTH_GUESS = 163.dp
private val MENU_GAP = 12.dp
private val MIN_CARD_WIDTH = 152.dp
private val MAX_CARD_WIDTH = 172.dp

/** The round avatar: the first letter of the name, or a person icon while there is no name. */
@Composable
private fun Avatar(name: String, size: Dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
        contentAlignment = Alignment.Center
    ) {
        val letter = name.trim().firstOrNull()?.uppercaseChar()
        if (letter != null) {
            Text(
                letter.toString(),
                style = if (size >= 64.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(Icons.Default.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

/** How long the card waits so it arrives together with the library's menu, which fades in a moment later. */
private const val CARD_DELAY_MS = 90L

/**
 * The card to the left of the ⋮ menu. Put it inside the Box that holds the ⋮ button: it lines up
 * with the menu's top. Tapping it calls [onClick] with the card's place on screen, so the Profile
 * page can grow out of it. With [instant] the card is simply there (no waiting, no fade): used when the
 * menu comes back while the Profile page shrinks into this card.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MenuProfileCard(name: String, instant: Boolean = false, onEditName: () -> Unit = {}, onClick: (IntRect) -> Unit) {
    val density = LocalDensity.current
    val screenWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    // As wide as the room beside the menu allows, but never tiny and never huge
    val cardWidth = (screenWidth - MENU_EDGE - MENU_WIDTH_GUESS - MENU_GAP - 12.dp).coerceIn(MIN_CARD_WIDTH, MAX_CARD_WIDTH)
    val fromRight = with(density) { (MENU_EDGE + MENU_WIDTH_GUESS + MENU_GAP).roundToPx() }
    // Filled in by the position provider, read when the card is tapped
    val place = androidx.compose.runtime.remember { arrayOf(IntRect.Zero) }
    val position = androidx.compose.runtime.remember(fromRight) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
            ): IntOffset {
                val at = IntOffset(maxOf(0, windowSize.width - fromRight - popupContentSize.width), anchorBounds.bottom)
                place[0] = IntRect(at, popupContentSize)
                return at
            }
        }
    }
    // How many days the app has been used, shown on the card
    val context = LocalContext.current
    val daysUsed by androidx.compose.runtime.produceState(0, context) {
        value = withContext(Dispatchers.IO) { ActivityLog.daysUsed(context) }
    }
    // Appears with the menu (same fade and grow from the corner), not a moment before it
    var shown by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(instant) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (!instant) kotlinx.coroutines.delay(CARD_DELAY_MS)
        shown = true
    }
    // Not focusable, so the menu keeps the keyboard/back handling and a tap outside closes both
    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
        androidx.compose.animation.AnimatedVisibility(
            visible = shown,
            enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120)) +
                    androidx.compose.animation.scaleIn(
                        androidx.compose.animation.core.tween(150),
                        initialScale = 0.85f,
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                    )
        ) {
            ManuCard(modifier = Modifier.width(cardWidth).clickable { onClick(place[0]) }) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // The avatar, with a small pencil to change the name right here
                    Box {
                        Avatar(name, 76.dp)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                                .clickable(onClickLabel = "Edit name", onClick = onEditName)
                        ) {
                            Icon(
                                Icons.Default.Edit, contentDescription = "Edit name",
                                modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Text(
                        text = name.ifBlank { "Profile" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = 1,
                        softWrap = false,
                        // A long name scrolls by itself, a short one stays still
                        modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE)
                    )
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    )
                    // How many days the app has been used (logged once a day, ActivityLog.kt)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            Icons.Default.CalendarToday, contentDescription = null,
                            modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = androidx.compose.ui.text.buildAnnotatedString {
                                append("Used for ")
                                pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface))
                                append(ProfileStats.days(daysUsed))
                                pop()
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(1f).basicMarquee(iterations = Int.MAX_VALUE)
                        )
                    }
                    // The way in
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 9.dp)
                    ) {
                        Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "View Profile",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier.weight(1f).padding(start = 8.dp)
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                            modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

/**
 * Opens [content] by growing it out of the card it was tapped from (and shrinking back into it on the
 * way out), instead of sliding in from the side. [origin] is the card's place on screen.
 */
@Composable
fun RevealFromCard(visible: Boolean, origin: IntRect, content: @Composable () -> Unit) {
    val progress by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(
            durationMillis = 340,
            easing = androidx.compose.animation.core.FastOutSlowInEasing
        ),
        label = "profileReveal"
    )
    if (!visible && progress == 0f) return
    val corner = with(LocalDensity.current) { 16.dp.toPx() }
    val surface = MaterialTheme.colorScheme.surface
    // The outer layer is the card's colour, clipped to a rectangle that grows from the card to the whole
    // screen. The page inside grows with it (zooming out of the card) and fades in on the way.
    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { } }
            .graphicsLayer {
                clip = true
                // A new shape each frame, so the clip follows the animation
                this.shape = RevealShape(origin, corner, progress)
            }
            .background(surface)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val sw = size.width
                    val sh = size.height
                    val from = if (sw > 0f && origin.width > 0) origin.width / sw else 0.3f
                    val scale = from + (1f - from) * progress
                    scaleX = scale
                    scaleY = scale
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0.5f)
                    // The page's centre travels from the card's centre to the screen's centre
                    translationX = (origin.center.x - sw / 2f) * (1f - progress)
                    translationY = (origin.center.y - sh / 2f) * (1f - progress)
                    alpha = ((progress - 0.25f) / 0.75f).coerceIn(0f, 1f)
                }
        ) { content() }
    }
}

/**
 * The full Profile page: who you are in the app (name, active since, plan, streak), a few numbers about
 * your use, your backup, a way into Settings, and support. Settings itself is unchanged.
 */
@Composable
fun ProfileScreen(
    settings: AppSettings,
    dao: TransactionDao,
    accounts: List<AccountSummary>,
    onOpenSettings: () -> Unit,
    onOpenExportImport: () -> Unit,
    onOpenRemoveAds: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val now = System.currentTimeMillis()
    val lastBackup = remember { lastExportTime(context) }
    val adFreeUntil = AdFreePass.until

    // ---- Numbers, read each time the page opens
    val total by dao.getTotalCount().collectAsState(initial = 0)
    var streak by remember { mutableStateOf(ProfileStats.Streak(0, 0, 0)) }
    var history by remember { mutableStateOf<List<AppEvent>>(emptyList()) }
    var daysUsed by remember { mutableStateOf(0) }
    LaunchedEffect(total) {
        daysUsed = withContext(Dispatchers.IO) { ActivityLog.daysUsed(context) }
        // The streak counts the days you added an entry (from the app's history), not the dates on the entries
        val (events, days) = withContext(Dispatchers.IO) {
            ActivityLog.events(context).let { it to AppEvents.entryDays(it) }
        }
        history = events
        streak = ProfileStats.streak(days, ActivityLog.todayNumber())
    }
    // The first time the app was opened (from the history), or the phone's own install date if that is earlier
    val activeSince = listOfNotNull(AppEvents.firstOpened(history), ActivityLog.osFirstInstall(context)).minOrNull()
        ?: System.currentTimeMillis()
    val update = rememberUpdateState()
    var historyOpen by remember { mutableStateOf(false) }
    // ---- Changing the name
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    if (editing) {
        ManuDialog(
            visible = true,
            title = "Your name",
            confirmText = "Save",
            onConfirm = {
                settings.updateDisplayName(draft.trim())
                editing = false
            },
            onDismiss = { editing = false }
        ) {
            ManuTextField(
                value = draft,
                onValueChange = { draft = it.take(30) },
                placeholder = { Text("Name", maxLines = 1) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }

    // Back closes the update history first, then the Profile page
    BackHandler(enabled = historyOpen) { historyOpen = false }
    Box(modifier = modifier.fillMaxSize()) {
        ManuScaffold(
            modifier = Modifier,
            contentPadding = PaddingValues(horizontal = 20.dp),
            topBar = {
                ManuTopBar(
                    title = "Profile",
                    modifier = Modifier.padding(horizontal = 20.dp),
                    navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
                    onNavigationClick = onClose
                )
            }
        ) { _ ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // ---- Who you are
                Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Avatar(settings.displayName, 88.dp)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { draft = settings.displayName; editing = true }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            settings.displayName.ifBlank { "Add your name" },
                            style = MaterialTheme.typography.headlineSmall,
                            color = if (settings.displayName.isBlank()) scheme.onSurfaceVariant else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(Icons.Default.Edit, "Edit name", modifier = Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                    }
                    Text(
                        "Active since ${SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(activeSince))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        "Used on ${ProfileStats.days(daysUsed)} in total",
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                    Text(
                        "Saved on this phone only",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                }

                // ---- Plan and streak
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
                ) {
                    StatusCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        // Seeing ads: the "no ads" symbol, as the way to remove them. Ad-free: the crown.
                        icon = if (adFreeUntil != null) CrownIcon else Icons.Default.Block,
                        label = "Plan",
                        value = if (adFreeUntil != null) "Ad-free" else "Free",
                        detail = if (adFreeUntil != null) ProfileStats.timeLeft(adFreeUntil - now) else "Remove ads for a day",
                        onClick = onOpenRemoveAds
                    )
                    StatusCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        icon = Icons.Default.LocalFireDepartment,
                        label = "Streak",
                        value = ProfileStats.days(streak.current),
                        detail = if (streak.current > 0) "Keep it going" else "Add an entry to start"
                    )
                }

                // ---- Your data
                ManuCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        ProfileRow(
                            title = "Last export",
                            subtitle = when {
                                lastBackup != null -> "${ProfileStats.ago(now, lastBackup)} · tap to export again"
                                lastExport(context) != null -> "Tap to export again"
                                total > 0 -> "Never. Export a copy so your records are safe."
                                else -> "Nothing to export yet"
                            },
                            icon = Icons.Default.ImportExport,
                            onClick = onOpenExportImport
                        )
                        ProfileRow(
                            title = "Settings",
                            subtitle = "Accounts, tags, defaults, theme and more",
                            icon = Icons.Default.Settings,
                            onClick = onOpenSettings
                        )
                    }
                }

                // ---- The app itself: version and updates
                ManuCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        ProfileRow(
                            title = when (update.status) {
                                UpdateStatus.AVAILABLE -> "Update available"
                                UpdateStatus.CHECKING -> "App version"
                                UpdateStatus.UP_TO_DATE -> "App is up to date"
                                UpdateStatus.UNKNOWN -> "App version"
                            },
                            subtitle = when (update.status) {
                                UpdateStatus.AVAILABLE -> "${update.current} installed · a new version is ready, tap to update"
                                UpdateStatus.CHECKING -> "${update.current} · checking for updates…"
                                UpdateStatus.UP_TO_DATE -> update.current
                                UpdateStatus.UNKNOWN -> "${update.current} · tap to look on Google Play"
                            },
                            icon = Icons.Default.SystemUpdate,
                            onClick = update.onClick
                        )
                        ProfileRow(
                            title = "App update history",
                            subtitle = "Every version installed on this phone",
                            icon = Icons.Default.History,
                            onClick = { historyOpen = true }
                        )
                    }
                }

                // ---- Support
                ManuCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        ProfileRow("Help", null, Icons.AutoMirrored.Filled.Help, onOpenHelp)
                        ProfileRow("Review app", null, Icons.Default.Star) { reviewApp(context) }
                        if (FEEDBACK_EMAIL.isNotBlank()) {
                            ProfileRow("Send feedback", null, Icons.AutoMirrored.Filled.Chat) { sendFeedback(context) }
                        }
                        ProfileRow("Privacy policy", null, Icons.Default.Lock) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
                            }
                        }
                        ProfileRow("About", null, Icons.Default.Info, onOpenAbout)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        ScreenTransition(visible = historyOpen) {
            UpdateHistoryScreen(history = history, onClose = { historyOpen = false })
        }
    }
}

/**
 * A screen listing every version of the app that was installed on this phone, oldest first: the first
 * install, then Update 1, Update 2 and so on, each with the version it came from, the date and the build.
 */
@Composable
fun UpdateHistoryScreen(history: List<AppEvent>, onClose: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val steps = AppEvents.versionHistory(history)
    val fmt = remember { SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()) }
    ManuScaffold(
        contentPadding = PaddingValues(horizontal = 20.dp),
        topBar = {
            ManuTopBar(
                title = "App update history",
                modifier = Modifier.padding(horizontal = 20.dp),
                navigationIcon = Icons.AutoMirrored.Filled.ArrowBack,
                onNavigationClick = onClose
            )
        }
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (steps.isEmpty()) {
                Text("Nothing recorded yet.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            var updates = 0
            steps.forEach { e ->
                val title = when (e.kind) {
                    AppEvents.INSTALL -> "Installed"
                    AppEvents.REINSTALL -> "Installed again"
                    else -> "Update ${++updates}"
                }
                ManuCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            AppEvents.cameFrom(e)?.let { "$it  →  ${e.versionName}" } ?: "Version ${e.versionName}",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            "${fmt.format(Date(e.time))} · build ${e.versionCode}",
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (steps.size <= 1) {
                Text(
                    "Each new version adds a line here the first time it is opened. Installing again from Android Studio " +
                            "with the same build number is not a new version, so it does not add one.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}


/** A small card with a status: an icon, what it is about, the value, and one line of detail. */
@Composable
private fun StatusCard(
    icon: ImageVector,
    label: String,
    value: String,
    detail: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    ManuCard(modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                minLines = 2,
                maxLines = 2
            )
        }
    }
}

@Composable
private fun ProfileRow(title: String, subtitle: String?, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** The clip of [RevealFromCard]: the card's rectangle at 0, the whole screen at 1, with the corners straightening out. */
private data class RevealShape(val origin: IntRect, val corner: Float, val progress: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(
        size: androidx.compose.ui.geometry.Size,
        layoutDirection: LayoutDirection,
        density: androidx.compose.ui.unit.Density
    ): androidx.compose.ui.graphics.Outline {
        fun mix(from: Float, to: Float) = from + (to - from) * progress
        return androidx.compose.ui.graphics.Outline.Rounded(
            androidx.compose.ui.geometry.RoundRect(
                left = mix(origin.left.toFloat(), 0f),
                top = mix(origin.top.toFloat(), 0f),
                right = mix(origin.right.toFloat(), size.width),
                bottom = mix(origin.bottom.toFloat(), size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(mix(corner, 0f))
            )
        )
    }
}

/**
 * The crown shown on the Plan card while there are no ads. (Material has no crown, so it is drawn here.)
 */
val CrownIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "Crown", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f
    ).path(fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black)) {
        moveTo(5f, 16f)
        lineTo(3f, 6f)
        lineTo(8.5f, 10f)
        lineTo(12f, 4f)
        lineTo(15.5f, 10f)
        lineTo(21f, 6f)
        lineTo(19f, 16f)
        close()
        moveTo(5f, 18f)
        horizontalLineTo(19f)
        verticalLineTo(20f)
        horizontalLineTo(5f)
        close()
    }.build()
}