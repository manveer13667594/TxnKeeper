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
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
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
/** The menu gets wider with a bigger font: this much for each 1.0 of extra font scale. */
private val MENU_WIDTH_PER_FONT_SCALE = 115.dp
/** On a narrow screen (large "display size") the whole card shrinks, but never below this. */
private const val MIN_CARD_SCALE = 0.55f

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

/**
 * Two arrows, one to the top left and one to the bottom right. The points are on a grid that runs from
 * 13 to 51 each way, which is the arrows plus the thickness of their lines.
 */
@Composable
private fun ExpandIcon(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val u = size.minDimension / 38f
        fun at(v: Float) = (v - 13f) * u
        val arrows = Path().apply {
            // top left: the head, then the shaft
            moveTo(at(27.7f), at(15.5f)); lineTo(at(15.5f), at(15.5f)); lineTo(at(15.5f), at(27.7f))
            moveTo(at(15.5f), at(15.5f)); lineTo(at(28.5f), at(28.5f))
            // bottom right
            moveTo(at(36.3f), at(48.5f)); lineTo(at(48.5f), at(48.5f)); lineTo(at(48.5f), at(36.3f))
            moveTo(at(48.5f), at(48.5f)); lineTo(at(35.5f), at(35.5f))
        }
        drawPath(arrows, color, style = Stroke(width = 4.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** How long the card waits so it arrives together with the library's menu, which fades in a moment later. */
private const val CARD_DELAY_MS = 90L

/**
 * The card to the left of the ⋮ menu. The pencil calls [onEditName] (also with the card's place), which
 * opens the Profile page with the name box. Put it inside the Box that holds the ⋮ button: it lines up
 * with the menu's top. Tapping it calls [onClick] with the card's place on screen, so the Profile
 * page can grow out of it. With [instant] the card is simply there (no waiting, no fade): used when the
 * menu comes back while the Profile page shrinks into this card.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MenuProfileCard(
    name: String,
    instant: Boolean = false,
    onEditName: (IntRect) -> Unit = {},
    onClick: (IntRect) -> Unit
) {
    val density = LocalDensity.current
    val screenWidth = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
    val menuWidth = MENU_WIDTH_GUESS + MENU_WIDTH_PER_FONT_SCALE * (density.fontScale - 1f).coerceAtLeast(0f)
    val room = screenWidth - MENU_EDGE - menuWidth - MENU_GAP - 12.dp
    // With room: as wide as it allows. Without: the same card, drawn smaller (text and spacing too), so
    // it still sits beside the menu instead of being pushed over it or off the screen
    val narrow = room < MIN_CARD_WIDTH
    val gap = if (narrow) 6.dp else MENU_GAP
    val cardScale = if (narrow) ((room + MENU_GAP - gap + 4.dp) / MIN_CARD_WIDTH).coerceIn(MIN_CARD_SCALE, 1f) else 1f
    val cardWidth = if (narrow) MIN_CARD_WIDTH else room.coerceAtMost(MAX_CARD_WIDTH)
    val cardDensity = if (narrow) {
        Density(density.density * cardScale, density.fontScale.coerceAtMost(1.15f))
    } else {
        density
    }
    val fromRight = with(density) { (MENU_EDGE + menuWidth + gap).roundToPx() }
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
        androidx.compose.runtime.CompositionLocalProvider(LocalDensity provides cardDensity) {
            androidx.compose.animation.AnimatedVisibility(
                visible = shown,
                enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(120)) +
                        androidx.compose.animation.scaleIn(
                            androidx.compose.animation.core.tween(150),
                            initialScale = 0.85f,
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                        )
            ) {
                // The whole card is the button (the pencil, when shown, keeps its own tap)
                ManuCard(
                    modifier = Modifier
                        .width(cardWidth)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClickLabel = "Open profile") { onClick(place[0]) }
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // The avatar. Until a name is added it has a small pencil to add one; after that the name
                        // is changed from the Profile page only
                        Box {
                            Avatar(name, 76.dp)
                            if (name.isBlank()) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape)
                                        .clickable(onClickLabel = "Edit name") { onEditName(place[0]) }
                                ) {
                                    Icon(
                                        Icons.Default.Edit, contentDescription = "Edit name",
                                        modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        // The name and how many days the app has been used (logged once a day,
                        // ActivityLog.kt) in one line, which scrolls by itself when it does not fit;
                        // today's date under it
                        val bold = androidx.compose.ui.text.SpanStyle(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = androidx.compose.ui.text.buildAnnotatedString {
                                    if (name.isNotBlank()) {
                                        pushStyle(bold)
                                        append(name.trim())
                                        pop()
                                    } else {
                                        append("You")
                                    }
                                    append(" used TxnKeeper ")
                                    pushStyle(bold)
                                    append(ProfileStats.days(daysUsed))
                                    pop()
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.fillMaxWidth().basicMarquee(iterations = Int.MAX_VALUE)
                            )
                            Text(
                                SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date()),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        // Expand arrows, hidden for now. To bring them back, uncomment:
                        // ExpandIcon(
                        //     MaterialTheme.colorScheme.onSurfaceVariant,
                        //     Modifier.align(Alignment.End).requiredSize(18.dp)
                        // )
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
    onShowTutorial: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** True when the page was opened with the pencil: the name box then comes up once the page is open. */
    editNameOnOpen: Boolean = false,
    onEditNameShown: () -> Unit = {}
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
    var usedDays by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var streakOpen by remember { mutableStateOf(false) }
    var widgetsOpen by remember { mutableStateOf(false) }
    var daysUsed by remember { mutableStateOf(0) }
    LaunchedEffect(total) {
        daysUsed = withContext(Dispatchers.IO) { ActivityLog.daysUsed(context) }
        // The streak counts the days the app was opened (ActivityLog.kt), not the dates on the entries
        val (events, days) = withContext(Dispatchers.IO) {
            ActivityLog.events(context) to ActivityLog.streakDays(context)
        }
        history = events
        // Only days since the app was installed; today counts, the app is open
        val installed = listOfNotNull(AppEvents.firstOpened(events), ActivityLog.osFirstInstall(context)).minOrNull()
            ?: System.currentTimeMillis()
        val installDay = ProfileStats.dayNumber(installed, java.util.TimeZone.getDefault().getOffset(installed) / 1000)
        val today = ActivityLog.todayNumber()
        usedDays = days.filter { it >= installDay }.toSet() + today
        streak = ProfileStats.streak(usedDays, today)
    }
    // The first time the app was opened (from the history), or the phone's own install date if that is earlier
    val activeSince = listOfNotNull(AppEvents.firstOpened(history), ActivityLog.osFirstInstall(context)).minOrNull()
        ?: System.currentTimeMillis()
    val update = rememberUpdateState()
    var historyOpen by remember { mutableStateOf(false) }
    // ---- Changing the name: typed right where it is shown (no box, no pop-up). Done on the keyboard,
    // the tick, a tap elsewhere, Back or leaving the page all keep what was typed.
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    val focusManager = LocalFocusManager.current
    val nameFocus = remember { FocusRequester() }
    fun startEditing() {
        val current = settings.displayName
        draft = TextFieldValue(current, selection = TextRange(current.length))   // cursor after the name
        editing = true
    }
    fun finishEditing() {
        if (!editing) return
        editing = false
        settings.updateDisplayName(draft.text.trim())
        focusManager.clearFocus()
    }
    LaunchedEffect(Unit) {
        if (editNameOnOpen) {
            // Let the page finish growing out of the card first
            kotlinx.coroutines.delay(420)
            startEditing()
            onEditNameShown()
        }
    }
    // The page can be closed while the name is still being typed
    DisposableEffect(Unit) {
        onDispose { if (editing) settings.updateDisplayName(draft.text.trim()) }
    }

    // Back closes a page opened from here first, then the Profile page
    BackHandler(enabled = historyOpen) { historyOpen = false }
    BackHandler(enabled = streakOpen) { streakOpen = false }
    BackHandler(enabled = widgetsOpen) { widgetsOpen = false }
    BackHandler(enabled = editing) { finishEditing() }
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { focusManager.clearFocus() } }
    ) {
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
                    val nameStyle = MaterialTheme.typography.headlineSmall.copy(textAlign = TextAlign.Center)
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !editing) { startEditing() }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (editing) {
                            var hadFocus by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) { nameFocus.requestFocus() }
                            // A bare text field: the same letters in the same place, only with a cursor
                            BasicTextField(
                                value = draft,
                                onValueChange = { if (it.text.length <= 30 && '\n' !in it.text) draft = it },
                                textStyle = nameStyle.copy(color = scheme.onSurface),
                                maxLines = 2,   // a long name moves to a second line instead of being cut
                                cursorBrush = SolidColor(scheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    capitalization = KeyboardCapitalization.Words,
                                    imeAction = ImeAction.Done
                                ),
                                keyboardActions = KeyboardActions(onDone = { finishEditing() }),
                                // As wide as the whole name (Min would be only its longest word), up to the page width
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .width(IntrinsicSize.Max)
                                    .focusRequester(nameFocus)
                                    .onFocusChanged {
                                        if (it.isFocused) hadFocus = true else if (hadFocus) finishEditing()
                                    },
                                decorationBox = { field ->
                                    Box(contentAlignment = Alignment.Center) {
                                        if (draft.text.isEmpty()) {
                                            Text("Your name", style = nameStyle, color = scheme.onSurfaceVariant.copy(alpha = 0.5f), maxLines = 1)
                                        }
                                        // A little spare room so the cursor never pushes the first letter out
                                        Box(Modifier.padding(horizontal = 4.dp)) { field() }
                                    }
                                }
                            )
                            Icon(
                                Icons.Default.Check, "Save name",
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { finishEditing() }
                                    .size(20.dp),
                                tint = scheme.primary
                            )
                        } else {
                            Text(
                                settings.displayName.ifBlank { "Add your name" },
                                style = nameStyle,
                                color = if (settings.displayName.isBlank()) scheme.onSurfaceVariant else scheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(Icons.Default.Edit, "Edit name", modifier = Modifier.size(16.dp), tint = scheme.onSurfaceVariant)
                        }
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
                        detail = if (adFreeUntil != null) ProfileStats.timeLeft(adFreeUntil - now) else null,
                        onClick = onOpenRemoveAds
                    )
                    StatusCard(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        icon = Icons.Default.LocalFireDepartment,
                        label = "Streak",
                        value = ProfileStats.days(streak.current),
                        onClick = { streakOpen = true }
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
                                UpdateStatus.UP_TO_DATE -> "${update.current} · opens Google Play"
                                UpdateStatus.UNKNOWN -> "${update.current} · tap to look on Google Play"
                            },
                            icon = Icons.Default.SystemUpdate,
                            onClick = update.onClick,
                            leavesApp = true
                        )
                        ProfileRow(
                            title = "App update history",
                            subtitle = "Every version installed on this phone",
                            icon = Icons.Default.History,
                            onClick = { historyOpen = true }
                        )
                    }
                }

                // ---- Widgets
                HomeWidgetsCard(onOpen = { widgetsOpen = true })

                // ---- Support
                ManuCard(modifier = Modifier.fillMaxWidth()) {
                    Column {
                        ProfileRow("Help", null, Icons.AutoMirrored.Filled.Help, onOpenHelp)
                        ProfileRow("Show tutorial", null, Icons.Default.PlayCircle, onShowTutorial)
                        // These three leave the app, and say so
                        ProfileRow(
                            "Review app", "Opens Google Play", Icons.Default.Star,
                            onClick = { reviewApp(context) }, leavesApp = true
                        )
                        if (FEEDBACK_EMAIL.isNotBlank()) {
                            ProfileRow(
                                "Send feedback", "Opens your email app", Icons.AutoMirrored.Filled.Chat,
                                onClick = { sendFeedback(context) }, leavesApp = true
                            )
                        }
                        ProfileRow(
                            "Privacy policy", "Opens in your browser", Icons.Default.Lock,
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PRIVACY_POLICY_URL)))
                                }
                            },
                            leavesApp = true
                        )
                        ProfileRow("About", null, Icons.Default.Info, onOpenAbout)
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        ScreenTransition(visible = streakOpen) {
            val offsetSeconds = java.util.TimeZone.getDefault().getOffset(activeSince) / 1000
            StreakScreen(
                dao = dao,
                usedDays = usedDays,
                firstDay = ProfileStats.dayNumber(activeSince, offsetSeconds),
                streak = streak,
                onClose = { streakOpen = false }
            )
        }
        ScreenTransition(visible = widgetsOpen) {
            WidgetsScreen(onClose = { widgetsOpen = false })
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
                    "Each new update shows the version it came from here.",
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
    detail: String? = null,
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
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}

@Composable
private fun ProfileRow(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    onClick: () -> Unit,
    /** True when the tap goes to another app: the arrow becomes the "opens outside" sign. */
    leavesApp: Boolean = false
) {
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
            if (leavesApp) Icons.AutoMirrored.Filled.OpenInNew else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = if (leavesApp) "Opens outside the app" else null,
            // The "opens outside" sign fills more of its box than the arrow, so it is drawn a little smaller
            modifier = Modifier.size(if (leavesApp) 20.dp else 24.dp),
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