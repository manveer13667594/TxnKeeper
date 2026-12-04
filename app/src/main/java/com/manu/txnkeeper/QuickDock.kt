package com.manu.txnkeeper

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

/** The three positions of the quick-action dock, left to right. */
const val DOCK_CAMERA = 0
const val DOCK_ADD = 1
const val DOCK_VOICE = 2

private val SLOT = 56.dp
private val DOCK_PAD = 6.dp

/**
 * Premium Frosted Liquid Glass Quick-Action Dock.
 *
 * This composable presents the primary home-screen actions (Camera, Add, Voice) inside a floating,
 * ultra-smooth frosted "liquid glass" capsule.
 *
 * ### Refined Liquid Glass Optics:
 * 1. **Frosted Translucency Density:**
 *    - Balanced opacity (~85-88% top, ~72-78% bottom) providing rich glass texture and depth
 *      without feeling overly sheer or washed out.
 * 2. **360-Degree Perimeter Rim Lighting:**
 *    - An angled diagonal brush (`Offset.Zero` to `Offset.Infinite`) provides continuous specular
 *      highlighting across ALL borders (top, bottom, left curve, right curve).
 * 3. **Fluid Droplet Indicator (Liquid Bubble):**
 *    - Volume-preserving stretch dynamic (`scaleX` expansion, `scaleY` compression) models surface tension.
 *    - Includes top-crescent specular highlight and bottom refraction edge for 3D liquid drop volume.
 * 4. **Tactile Icon Dynamics & Micro-Interactions:**
 *    - Smooth color transitions and subtle scale micro-animations for active/inactive slots.
 */
@Composable
fun QuickDock(
    focused: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    /** While a swipe is in progress: how far it has gone, in slots from the + (-1 = camera, 1 = mic). Null otherwise. */
    drag: Float? = null,
    /** Put on the + slot, so the tutorial can point at it. */
    addSlotModifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val shape = CircleShape
    val slotPx = with(LocalDensity.current) { SLOT.toPx() }

    // --- Physics & Motion State ---
    // Position of the active bubble in slots (0f, 1f, or 2f). Animates smoothly with spring physics.
    val position = remember { Animatable(focused.toFloat()) }

    // A finger sliding on the dock itself: where the bubble is, in slots from the +. Null otherwise.
    // Here the bubble goes WITH the finger (slide right = mic), the opposite of a swipe on the screen.
    var fingerDrag by remember { mutableStateOf<Float?>(null) }
    val select by rememberUpdatedState(onSelect)
    val activeDrag = fingerDrag ?: drag
    // The icon under the bubble is the one lit up
    val highlighted = activeDrag?.let { (DOCK_ADD + it).roundToInt().coerceIn(DOCK_CAMERA, DOCK_VOICE) } ?: focused

    // Snap immediately during touch drag interaction
    LaunchedEffect(activeDrag) {
        if (activeDrag != null) position.snapTo(DOCK_ADD + activeDrag)
    }

    // Animate to target slot when focus changes or drag ends
    LaunchedEffect(focused, activeDrag == null) {
        if (activeDrag == null) {
            position.animateTo(
                focused.toFloat(),
                spring(
                    dampingRatio = 0.62f, // Slightly underdamped for liquid elastic rebound
                    stiffness = Spring.StiffnessMedium
                )
            )
        }
    }

    // Liquid elongation factor: As the bubble moves faster across slots, stretch expands horizontally
    // while compression flattens vertically to preserve visual volume (liquid drop effect).
    val distanceToTarget = abs(focused - position.value)
    val stretch = 1f + minOf(distanceToTarget, 1.5f) * 0.28f
    val squeeze = 1f - (stretch - 1f) * 0.35f

    // --- Theme & Glass Optics Setup ---
    // Determine luminance to optimize glass translucency for both Dark and Light themes
    val isDarkTheme = scheme.background.luminance() < 0.5f

    // Glass body colors: rich frosted-glass fill without whitish opacity wash in dark mode
    val glassTopColor = if (isDarkTheme) {
        lerp(scheme.surface, scheme.surfaceVariant, 0.35f).copy(alpha = 0.88f)
    } else {
        lerp(scheme.surface, scheme.surfaceVariant, 0.08f).copy(alpha = 0.85f)
    }
    val glassBottomColor = if (isDarkTheme) {
        scheme.surface.copy(alpha = 0.78f)
    } else {
        scheme.surface.copy(alpha = 0.72f)
    }

    // Specular highlight catching ambient top light
    val specularTopHighlight = if (isDarkTheme) {
        scheme.primary.copy(alpha = 0.10f)
    } else {
        Color.White.copy(alpha = 0.35f)
    }

    // 360-Degree Angled Perimeter Rim Border:
    // Soft, delicate edge lighting across all borders in both dark and light modes.
    val glassRimBorder = Brush.linearGradient(
        colors = if (isDarkTheme) {
            listOf(
                scheme.primary.copy(alpha = 0.25f),        // Top-left soft specular glint
                scheme.primary.copy(alpha = 0.14f),        // Top-right subtle accent edge
                scheme.outlineVariant.copy(alpha = 0.12f),  // Bottom-right soft edge definition
                scheme.primary.copy(alpha = 0.16f)         // Bottom-left gentle glow
            )
        } else {
            listOf(
                scheme.primary.copy(alpha = 0.22f),        // Top-left soft primary glint
                scheme.primary.copy(alpha = 0.16f),        // Top-right delicate primary tint
                scheme.onSurface.copy(alpha = 0.12f),      // Bottom-right soft shadow definition
                scheme.outlineVariant.copy(alpha = 0.16f)   // Bottom-left subtle rim definition
            )
        },
        start = Offset.Zero,
        end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
    )

    // Inner refraction sheen across upper curve of glass capsule
    val specularSheenGradient = Brush.verticalGradient(
        colors = listOf(specularTopHighlight, Color.Transparent),
        endY = 110f
    )

    Box(
        modifier = modifier
            // 1. Soft Outer Blur Shadow: Subtle drop shadow falling outside the capsule over items behind it
            .drawBehind {
                val shadowColor = if (isDarkTheme) Color.Black.copy(alpha = 0.40f) else Color.Black.copy(alpha = 0.16f)
                val blurRadius = 9.dp.toPx()
                val offsetY = 3.5.dp.toPx()

                drawIntoCanvas { canvas ->
                    val paint = Paint().apply {
                        color = shadowColor
                        asFrameworkPaint().maskFilter = android.graphics.BlurMaskFilter(
                            blurRadius,
                            android.graphics.BlurMaskFilter.Blur.NORMAL
                        )
                    }
                    canvas.drawRoundRect(
                        left = -2.dp.toPx(),
                        top = offsetY,
                        right = size.width + 2.dp.toPx(),
                        bottom = size.height + offsetY + 3.dp.toPx(),
                        radiusX = size.height / 2f,
                        radiusY = size.height / 2f,
                        paint = paint
                    )
                }
            }
            // 2. Volumetric Elevating Shadow: Subtle elevation above screen content
            .shadow(
                elevation = if (isDarkTheme) 8.dp else 6.dp,
                shape = shape,
                ambientColor = if (isDarkTheme) Color.Black.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.12f),
                spotColor = if (isDarkTheme) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.20f)
            )
            .clip(shape)
            // Slide the bubble to a button and let go to open it. This takes the touch, so the screen's
            // own swipe (which works the other way round) does not also react to it.
            .pointerInput(slotPx) {
                // Slots from the + (the middle of the dock) to the finger
                fun slotsAt(x: Float) = ((x - size.width / 2f) / slotPx).coerceIn(-1f, 1f)
                detectHorizontalDragGestures(
                    onDragStart = { fingerDrag = slotsAt(it.x) },
                    onDragCancel = { fingerDrag = null },
                    onDragEnd = {
                        val slot = fingerDrag?.let { (DOCK_ADD + it).roundToInt() } ?: DOCK_ADD
                        fingerDrag = null
                        // Let go on the + (where it started): nothing opens
                        if (slot != DOCK_ADD) select(slot)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        fingerDrag = slotsAt(change.position.x)
                    }
                )
            }
            // 2. Base Glass Chamber Gradient (Frosted translucent fill)
            .background(Brush.verticalGradient(listOf(glassTopColor, glassBottomColor)))
            // 3. Top Specular Refraction Layer (Curved glass highlight)
            .background(specularSheenGradient)
            // 4. Complete 360-Degree Perimeter Rim Lighting Border (Soft, delicate definition)
            .border(1.dp, glassRimBorder, shape)
            .padding(DOCK_PAD)
    ) {
        // --- Liquid Droplet (Active Selection Bubble) ---
        // Floating liquid sphere suspended inside the glass capsule
        Box(
            modifier = Modifier
                .offset { IntOffset((position.value * slotPx).roundToInt(), 0) }
                .size(SLOT)
                // Fluid Deformation Physics (Stretch & Squeeze)
                .graphicsLayer {
                    scaleX = stretch
                    scaleY = squeeze
                }
                // Soft glow shadow under active liquid droplet
                .shadow(
                    elevation = 6.dp,
                    shape = shape,
                    ambientColor = scheme.primary.copy(alpha = 0.4f),
                    spotColor = scheme.primary.copy(alpha = 0.6f)
                )
                .clip(shape)
                // Vibrant Liquid Core Gradient
                .background(
                    Brush.verticalGradient(
                        listOf(
                            scheme.primary,
                            lerp(scheme.primary, scheme.secondary, 0.25f)
                        )
                    )
                )
                // Specular Drop Highlight (Internal liquid gloss reflection on top crescent)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.40f),
                            Color.Transparent
                        ),
                        endY = 45f
                    )
                )
                // Bottom Liquid Refraction Edge (Enhances 3D spherical depth)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Black.copy(alpha = 0.15f)
                        ),
                        startY = 90f
                    )
                )
        )

        // --- Dock Action Slots (Camera, Add, Mic) ---
        Row {
            DockSlot(
                inFocus = highlighted == DOCK_CAMERA,
                label = "Scan receipt",
                onClick = { onSelect(DOCK_CAMERA) }
            ) { tint ->
                Icon(AppIcons.CameraAlt, contentDescription = null, tint = tint)
            }
            DockSlot(
                inFocus = highlighted == DOCK_ADD,
                label = "Add transaction",
                onClick = { onSelect(DOCK_ADD) },
                modifier = addSlotModifier
            ) { tint ->
                Icon(Icons.Default.Add, contentDescription = null, tint = tint)
            }
            DockSlot(
                inFocus = highlighted == DOCK_VOICE,
                label = "Add by voice",
                onClick = { onSelect(DOCK_VOICE) }
            ) { tint ->
                Icon(Icons.Default.Mic, contentDescription = null, tint = tint)
            }
        }
    }
}

/**
 * Individual action slot within the [QuickDock].
 *
 * Handles touch interactions, semantics, and micro-scale animations for active state feedback.
 */
@Composable
private fun DockSlot(
    inFocus: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit
) {
    val scheme = MaterialTheme.colorScheme

    // Smooth icon color animation when focus state changes
    val tint by animateColorAsState(
        targetValue = if (inFocus) scheme.onPrimary else scheme.onSurfaceVariant.copy(alpha = 0.85f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dockIconTint"
    )

    // Subtle scale feedback for the focused icon to enhance tactile feel
    val iconScale by animateFloatAsState(
        targetValue = if (inFocus) 1.08f else 1.0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessLow),
        label = "dockIconScale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(SLOT)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClickLabel = label,
                onClick = onClick
            )
            .graphicsLayer {
                scaleX = iconScale
                scaleY = iconScale
            }
    ) {
        icon(tint)
    }
}

// ============================================================================
// PREVIEWS
// ============================================================================

@Preview(name = "Quick Dock - Light", showBackground = true)
@Composable
private fun QuickDockPreviewLight() {
    MaterialTheme {
        Surface(
            modifier = Modifier.padding(24.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            QuickDock(
                focused = DOCK_ADD,
                onSelect = {}
            )
        }
    }
}

@Preview(name = "Quick Dock - Dark", showBackground = true)
@Composable
private fun QuickDockPreviewDark() {
    MaterialTheme(colorScheme = androidx.compose.material3.darkColorScheme()) {
        Surface(
            modifier = Modifier.padding(24.dp),
            color = MaterialTheme.colorScheme.background
        ) {
            QuickDock(
                focused = DOCK_CAMERA,
                onSelect = {}
            )
        }
    }
}
