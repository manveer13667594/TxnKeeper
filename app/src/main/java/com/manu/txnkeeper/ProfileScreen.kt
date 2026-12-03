package com.manu.txnkeeper

import androidx.compose.foundation.background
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
private val MENU_EDGE = 8.dp
private val MENU_WIDTH_GUESS = 224.dp
private val MENU_GAP = 12.dp
private val MIN_CARD_WIDTH = 104.dp
private val MAX_CARD_WIDTH = 150.dp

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
            Text(letter.toString(), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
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
@Composable
fun MenuProfileCard(name: String, instant: Boolean = false, onClick: (IntRect) -> Unit) {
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
                    modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp, horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Avatar(name, 60.dp)
                    Text(
                        text = name.ifBlank { "Profile" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            "View profile",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        Icon(
                            Icons.Default.OpenInFull,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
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
 * The full Profile page: your name (kept on this phone only) and the pages that used to crowd the ⋮ menu.
 */
@Composable
fun ProfileScreen(
    settings: AppSettings,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    ManuScaffold(
        modifier = modifier,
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
            // ---- You
            ManuCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Avatar(settings.displayName, 56.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                settings.displayName.ifBlank { "Your name" },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "Saved on this phone only",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    ManuTextField(
                        value = settings.displayName,
                        onValueChange = { settings.updateDisplayName(it) },
                        placeholder = { Text("Name", maxLines = 1) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // ---- The pages that used to be in the ⋮ menu
            ManuCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    MoreRow("Help", Icons.AutoMirrored.Filled.Help, onOpenHelp)
                    if (FEEDBACK_EMAIL.isNotBlank()) {
                        MoreRow("Send feedback", Icons.AutoMirrored.Filled.Chat) { sendFeedback(context) }
                    }
                    MoreRow("About", Icons.Default.Info, onOpenAbout)
                }
            }
        }
    }
}

@Composable
private fun MoreRow(title: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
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