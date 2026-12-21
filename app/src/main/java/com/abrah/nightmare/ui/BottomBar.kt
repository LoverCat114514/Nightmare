package com.abrah.nightmare.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abrah.nightmare.R
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * ⭐⭐⭐ The floating pill bottom bar — the destinations, one tap away (the user's
 * mock, 2026-11-04: exteraGram's floating capsule navigation).
 *
 * ⭐  **Replaces the drawer as the way to move between destinations** — five slots:
 * Canvas | Models | Flows (or More) | Results | Settings.
 *
 * ⭐  **Long-press & slide lens interaction**:
 * - Keeps the existing themed floating bar look unchanged at rest.
 * - Long-pressing (~150 ms) OR pressing and sliding horizontally expands a floating
 *   Liquid Glass magnification lens ([LiquidGlassLens]) that tracks the finger with
 *   elastic stretch-and-squash physics, rubber-band edges, slot proximity tint/scale,
 *   and crisp cross-slot haptics.
 * - Zero sheets or menus open mid-slide; navigation fires strictly on release at the
 *   final hovered slot.
 */

/** The five slots, in bar order. Derived from state, not stored — one source of truth. */
enum class BottomDest { CANVAS, MODELS, MORE, FLOWS, RESULTS, SETTINGS }

/**
 * ⭐ Where a bar release lands: the tapped slot, CANVAS when the already-selected slot is
 * tapped (or dragged back onto), and MORE as an action with no slot of its own.
 * ⚠ A drag released on the selected slot settles back without navigating.
 */
internal fun bottomBarRelease(dest: BottomDest, selected: BottomDest, isShortTap: Boolean): BottomDest? {
    if (!isShortTap && dest == selected) return null
    return when (dest) {
        BottomDest.CANVAS -> BottomDest.CANVAS
        BottomDest.MORE -> BottomDest.MORE
        else -> if (isShortTap && dest == selected) BottomDest.CANVAS else dest
    }
}

/**
 * ⭐  What one full bar occupies above the system navigation area: the capsule
 * (64.dp) plus its 12.dp hover gap, plus 8.dp of breathing room for whatever
 * sits above it (the canvas RunBar). CanvasScreen pads its RunBar up by this.
 */
val BOTTOM_BAR_RESERVE: Dp = 84.dp

/**
 * Icons for the slots [SaveIcon.kt] had no glyph for — hand-built to avoid pulling in
 * `material-icons-extended`.
 */
val CanvasIcon: ImageVector by lazy {
    glyph(
        "Canvas",
        "M3 3h18v18H3V3zm2 2v14h14V5H5zm2.5 9.5l2.5-3 1.83 2.2L14.5 10l4 4.5h-13l1-1z",
    )
}
val MoreIcon: ImageVector by lazy {
    glyph(
        "MoreHoriz",
        "M6 10c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm12 0c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2zm-6 0c-1.1 0-2 .9-2 2s.9 2 2 2 2-.9 2-2-.9-2-2-2z",
    )
}
val SettingsIcon: ImageVector by lazy {
    glyph(
        "SettingsGear",
        "M19.14 12.94c.04-.3.06-.61.06-.94 0-.32-.02-.64-.07-.94l2.03-1.58a.49.49 0 0 0 .12-.61l-1.92-3.32a.488.488 0 0 0-.59-.22l-2.39.96c-.5-.38-1.03-.7-1.62-.94l-.36-2.54a.484.484 0 0 0-.48-.41h-3.84c-.24 0-.43.17-.47.41l-.36 2.54c-.59.24-1.13.57-1.62.94l-2.39-.96c-.22-.08-.47 0-.59.22L2.74 8.87c-.12.21-.08.47.12.61l2.03 1.58c-.05.3-.09.63-.09.94s.02.64.07.94l-2.03 1.58a.49.49 0 0 0-.12.61l1.92 3.32c.12.22.37.29.59.22l2.39-.96c.5.38 1.03.7 1.62.94l.36 2.54c.05.24.24.41.48.41h3.84c.24 0 .44-.17.47-.41l.36-2.54c.59-.24 1.13-.56 1.62-.94l2.39.96c.22.08.47 0 .59-.22l1.92-3.32c.12-.22.07-.47-.12-.61l-2.01-1.58zM12 15.6c-1.98 0-3.6-1.62-3.6-3.6s1.62-3.6 3.6-3.6 3.6 1.62 3.6 3.6-1.62 3.6-3.6 3.6z",
    )
}

@Composable
fun NightmareBottomBar(
    selected: BottomDest,
    onCanvas: () -> Unit,
    onModels: () -> Unit,
    onFlows: () -> Unit,
    onResults: () -> Unit,
    onSettings: () -> Unit,
    onMore: (() -> Unit)? = null,
    /** ⭐ Where a slot was tapped: its centre as a fraction of the screen height —
     * a destination card unfolds out of this point (2026-11-06). */
    onAnchor: (Float) -> Unit = {},
    modelsBusy: Boolean,
    hideFlows: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val allSlots = listOf(
        Triple(BottomDest.CANVAS, CanvasIcon, stringResource(R.string.nav_canvas)),
        Triple(BottomDest.MODELS, ModelsIcon, stringResource(R.string.nav_models)),
        Triple(BottomDest.FLOWS, FlowsIcon, stringResource(R.string.nav_flows)),
        Triple(BottomDest.RESULTS, ResultsIcon, stringResource(R.string.nav_results)),
        Triple(BottomDest.SETTINGS, SettingsIcon, stringResource(R.string.nav_settings)),
    )
    val slots = if (hideFlows) {
        listOf(
            Triple(BottomDest.CANVAS, CanvasIcon, stringResource(R.string.nav_canvas)),
            Triple(BottomDest.MODELS, ModelsIcon, stringResource(R.string.nav_models)),
            Triple(BottomDest.MORE, MoreIcon, "更多"),
            Triple(BottomDest.RESULTS, ResultsIcon, stringResource(R.string.nav_results)),
            Triple(BottomDest.SETTINGS, SettingsIcon, stringResource(R.string.nav_settings)),
        )
    } else allSlots

    val currentSelected by rememberUpdatedState(selected)
    val currentOnCanvas by rememberUpdatedState(onCanvas)
    val currentOnModels by rememberUpdatedState(onModels)
    val currentOnFlows by rememberUpdatedState(onFlows)
    val currentOnResults by rememberUpdatedState(onResults)
    val currentOnSettings by rememberUpdatedState(onSettings)
    val currentOnMore by rememberUpdatedState(onMore)
    val currentOnAnchor by rememberUpdatedState(onAnchor)

    val haptic = LocalHapticFeedback.current
    val touchSlop = LocalViewConfiguration.current.touchSlop
    val scope = rememberCoroutineScope()
    val slotCoordsMap = remember { mutableStateMapOf<BottomDest, LayoutCoordinates>() }

    fun reportAnchor(dest: BottomDest) {
        slotCoordsMap[dest]?.let { c ->
            if (c.isAttached) {
                val root = c.findRootCoordinates()
                currentOnAnchor(
                    ((c.positionInRoot().y + c.size.height / 2f) /
                        root.size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                )
            }
        }
    }

    fun dispatchDestination(dest: BottomDest, isShortTap: Boolean) {
        reportAnchor(dest)
        when (bottomBarRelease(dest, currentSelected, isShortTap)) {
            null -> {}
            BottomDest.CANVAS -> currentOnCanvas()
            BottomDest.MODELS -> currentOnModels()
            BottomDest.MORE -> currentOnMore?.invoke()
            BottomDest.FLOWS -> currentOnFlows()
            BottomDest.RESULTS -> currentOnResults()
            BottomDest.SETTINGS -> currentOnSettings()
        }
    }

    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val accentColor = MaterialTheme.colorScheme.primary
    val restingPillColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface

    Box(
        modifier.fillMaxSize(),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp),
            ) {
                val density = LocalDensity.current
                val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                val barHeightPx = with(density) { 64.dp.toPx() }
                val slotCount = slots.size.coerceAtLeast(1)
                val slotWidthDp = maxWidth / slotCount
                val slotWidthPx = totalWidthPx / slotCount
                val pillWidthDp = slotWidthDp - 8.dp
                val pillHeightDp = 56.dp

                val selectedIdx = slots.indexOfFirst { it.first == selected }.coerceAtLeast(0)
                val restingCenterX = (selectedIdx + 0.5f) * slotWidthPx

                var isLensActive by remember { mutableStateOf(false) }
                var dragCenterX by remember { mutableFloatStateOf(restingCenterX) }
                var hoveredSlot by remember { mutableIntStateOf(selectedIdx) }
                var targetStretchX by remember { mutableFloatStateOf(0f) }

                val expandProgress by animateFloatAsState(
                    targetValue = if (isLensActive) 1f else 0f,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
                    label = "lensExpand",
                )
                val animatedCenterX by animateFloatAsState(
                    targetValue = if (isLensActive) dragCenterX else restingCenterX,
                    animationSpec = if (isLensActive) {
                        spring(dampingRatio = 0.85f, stiffness = 900f)
                    } else {
                        spring(dampingRatio = 0.84f, stiffness = 460f)
                    },
                    label = "lensCenterX",
                )
                val animatedStretchX by animateFloatAsState(
                    targetValue = if (isLensActive) targetStretchX else 0f,
                    animationSpec = spring(dampingRatio = 0.58f, stiffness = 360f),
                    label = "lensStretchX",
                )

                fun slotIndexForX(x: Float): Int =
                    (x / slotWidthPx).toInt().coerceIn(0, slotCount - 1)

                fun rubberBandCenter(x: Float): Float {
                    val minC = slotWidthPx * 0.5f
                    val maxC = totalWidthPx - slotWidthPx * 0.5f
                    return when {
                        x < minC -> minC - (minC - x) * 0.24f
                        x > maxC -> maxC + (x - maxC) * 0.24f
                        else -> x
                    }
                }

                // ── Layer 1: Original themed floating capsule base (UNCHANGED look) ──
                Surface(
                    shape = RoundedCornerShape(percent = 50),
                    color = if (com.abrah.nightmare.canvas.CanvasColors.customBackgroundActive) Color.White.copy(alpha = 0.72f)
                        else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.95f),
                    tonalElevation = 0.dp,
                    shadowElevation = 8.dp,
                    border = BorderStroke(
                        1.5.dp,
                        if (com.abrah.nightmare.canvas.CanvasColors.customBackgroundActive) Color.White.copy(alpha = 0.75f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f),
                    ),
                    modifier = Modifier.fillMaxSize(),
                ) {}

                // ── Layer 2: Resting pill -> Floating Liquid Glass Lens (unclipped!) ──
                LiquidGlassLens(
                    pillWidth = pillWidthDp,
                    pillHeight = pillHeightDp,
                    centerXPx = animatedCenterX,
                    barHeightPx = barHeightPx,
                    expandProgress = expandProgress,
                    stretchX = animatedStretchX,
                    accentColor = accentColor,
                    restingColor = restingPillColor,
                    isDark = isDark,
                )

                // ── Layer 3: Unified Gesture + Interactive Slots Row ──
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(slots, totalWidthPx) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val downPos = down.position
                                var lastX = downPos.x
                                var lastTime = down.uptimeMillis
                                var activated = false
                                var stretchDecayJob: Job? = null
                                var cancelled = false
                                val startSlot = slotIndexForX(downPos.x)
                                var currentHover = startSlot

                                val longPressJob: Job = scope.launch {
                                    delay(150L)
                                    if (!activated && !cancelled) {
                                        activated = true
                                        isLensActive = true
                                        currentHover = startSlot
                                        hoveredSlot = startSlot
                                        dragCenterX = (startSlot + 0.5f) * slotWidthPx
                                        targetStretchX = 0f
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                }

                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: event.changes.firstOrNull()
                                            ?: break

                                        if (!change.pressed) {
                                            longPressJob.cancel()
                                            if (activated) {
                                                val finalIdx = currentHover.coerceIn(0, slotCount - 1)
                                                val finalDest = slots[finalIdx].first
                                                isLensActive = false
                                                targetStretchX = 0f
                                                dispatchDestination(finalDest, isShortTap = false)
                                            } else if (!cancelled) {
                                                val tapIdx = slotIndexForX(change.position.x)
                                                dispatchDestination(slots[tapIdx].first, isShortTap = true)
                                            }
                                            break
                                        }

                                        val pos = change.position
                                        val dxFromDown = pos.x - downPos.x
                                        val dyFromDown = pos.y - downPos.y

                                        if (!activated) {
                                            if (abs(dxFromDown) > touchSlop && abs(dxFromDown) >= abs(dyFromDown) * 0.75f) {
                                                // Immediate horizontal slide activates the lens right away
                                                longPressJob.cancel()
                                                activated = true
                                                isLensActive = true
                                                currentHover = slotIndexForX(pos.x)
                                                hoveredSlot = currentHover
                                                dragCenterX = rubberBandCenter(pos.x)
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                change.consume()
                                            } else if (abs(dyFromDown) > touchSlop * 1.6f) {
                                                // Vertical swipe away cancels cleanly
                                                longPressJob.cancel()
                                                cancelled = true
                                                break
                                            }
                                        } else {
                                            change.consume()
                                            val dtMs = (change.uptimeMillis - lastTime).coerceAtLeast(1L)
                                            val vx = ((pos.x - lastX) / dtMs) * 1000f
                                            lastX = pos.x
                                            lastTime = change.uptimeMillis

                                            dragCenterX = rubberBandCenter(pos.x)
                                            targetStretchX = (abs(vx) / 2800f).coerceIn(0f, 0.16f)
                                            stretchDecayJob?.cancel()
                                            stretchDecayJob = scope.launch {
                                                delay(70L)
                                                targetStretchX = 0f
                                            }

                                            val newHover = slotIndexForX(pos.x)
                                            if (newHover != currentHover) {
                                                currentHover = newHover
                                                hoveredSlot = newHover
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        }
                                    }
                                } finally {
                                    longPressJob.cancel()
                                    stretchDecayJob?.cancel()
                                    if (isLensActive) {
                                        isLensActive = false
                                        targetStretchX = 0f
                                    }
                                }
                            }
                        },
                ) {
                    slots.forEachIndexed { idx, (dest, icon, label) ->
                        val isSel = dest == selected
                        val slotCenterX = (idx + 0.5f) * slotWidthPx
                        // Real-time proximity (0..1) of the floating liquid glass lens to this slot
                        val proximity = (1f - abs(animatedCenterX - slotCenterX) / slotWidthPx)
                            .coerceIn(0f, 1f)
                        val lensHighlight = proximity * expandProgress
                        val itemScale = 1f + 0.12f * lensHighlight
                        val iconTint = lerp(onSurfaceColor, accentColor, lensHighlight)
                        val labelAlpha = (if (isSel) 1f else 0.62f) + (1f - (if (isSel) 1f else 0.62f)) * lensHighlight

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .onGloballyPositioned { slotCoordsMap[dest] = it }
                                .graphicsLayer {
                                    scaleX = itemScale
                                    scaleY = itemScale
                                }
                                .semantics { contentDescription = label },
                        ) {
                            Box {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(22.dp),
                                )
                                if (dest == BottomDest.MODELS && modelsBusy) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 4.dp, y = (-2).dp)
                                            .size(7.dp)
                                            .background(accentColor, CircleShape),
                                    )
                                }
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 10.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = iconTint,
                                modifier = Modifier.alpha(labelAlpha.coerceIn(0f, 1f)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * ⭐⭐ MOVED HERE (2026-11-04) from the retired `ShellDrawer.kt`: the shell RAM pill is the
 * bottom bar's neighbour now — the Run bar carries it, the shell it reported to is gone.
 */
/** ⭐ The Model card's badge: what the checkpoint the flow needs is doing. */
enum class LoadState { IDLE, LOADING, LOADED, NONE }

/**
 * ⭐ What the shell RAM pill's Model card and the Run bar's RAM pill show — built in `MainActivity` from
 * the view model's `CanvasLoad` ([model] is the name, never with "(idle)" glued on any more).
 */
data class ShellLoad(
    val model: String,
    val state: LoadState,
    val ramFree: String,
    val ramTotal: String,
    /** ⭐ The battery temperature, whole °C, or null ([com.abrah.nightmare.HarnessViewModel.CanvasLoad.batteryTempC]). */
    val tempC: String? = null,
)

/** ⭐ THE RAM line, drawer and run bar alike: free / total, and the temperature when the phone gives one. */
@Composable
internal fun ramLine(load: ShellLoad): String =
    load.tempC?.let { stringResource(R.string.shell_ram_temp, load.ramFree, load.ramTotal, it) }
        ?: stringResource(R.string.shell_ram, load.ramFree, load.ramTotal)
