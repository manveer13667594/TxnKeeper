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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Info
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
 * The "More" page and the small profile card that sits beside the ⋮ menu. Everything here is built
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
private val CARD_WIDTH = 104.dp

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

/**
 * The small card to the left of the ⋮ menu. Put it inside the Box that holds the ⋮ button: it lines up
 * with the menu's top. Tapping it calls [onClick].
 */
@Composable
fun MenuProfileCard(name: String, onClick: () -> Unit) {
    val density = LocalDensity.current
    val fromRight = with(density) { (MENU_EDGE + MENU_WIDTH_GUESS + MENU_GAP + CARD_WIDTH).roundToPx() }
    val position = androidx.compose.runtime.remember(fromRight) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize
            ) = IntOffset(maxOf(0, windowSize.width - fromRight), anchorBounds.bottom)
        }
    }
    // Not focusable, so the menu keeps the keyboard/back handling and a tap outside closes both
    Popup(popupPositionProvider = position, properties = PopupProperties(focusable = false)) {
        ManuCard(modifier = Modifier.width(CARD_WIDTH).clickable(onClick = onClick)) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Avatar(name, 44.dp)
                Text(
                    text = name.ifBlank { "Profile" },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "More",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * The full "More" page: your name (kept on this phone only) and the pages that used to crowd the ⋮ menu.
 */
@Composable
fun MoreScreen(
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
                title = "More",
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
