@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.lumina.tv.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.window.DialogProperties
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal data class TvFocusNode<T>(val id: T, val x: Float, val y: Float)

/** Target, nearest in this region, region entry, then global navigation. */
internal fun <T> focusRecoveryChain(
    current: T?, direction: FocusDirection, available: List<TvFocusNode<T>>,
    target: T? = null, entry: T? = null, navigation: T? = null,
): List<T> {
    val origin = available.firstOrNull { it.id == current }
    val local = available.filter { it.id != current && it.id != entry && it.id != navigation }
    val neighbors = if (origin == null) local else local.sortedWith(
        compareBy<TvFocusNode<T>> {
            val ahead = when (direction) {
                FocusDirection.Left -> it.x < origin.x
                FocusDirection.Right -> it.x > origin.x
                FocusDirection.Up -> it.y < origin.y
                FocusDirection.Down -> it.y > origin.y
                else -> true
            }
            if (ahead) 0 else 1
        }.thenBy { (it.x - origin.x) * (it.x - origin.x) + (it.y - origin.y) * (it.y - origin.y) },
    )
    return (listOfNotNull(target) + neighbors.map { it.id } + listOfNotNull(entry, navigation)).distinct()
}

/** Shared, device-independent failure contract. Never clear the current focus. */
internal fun <T> attemptFocusRecovery(
    direction: FocusDirection, candidates: List<T>, request: (T) -> Boolean,
    log: (String) -> Unit,
): Boolean {
    for ((index, candidate) in candidates.distinct().withIndex()) {
        try {
            if (request(candidate)) return true
            log("tvFocus direction=$direction candidate=$index rejected")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IllegalStateException) {
            log("tvFocus direction=$direction candidate=$index unattached: ${failure.message}")
        }
    }
    log("tvFocus direction=$direction exhausted; retaining current focus")
    return false
}

internal class TvFocusRegion {
    val nodes = linkedMapOf<FocusRequester, TvFocusNode<FocusRequester>>()
    var current: FocusRequester? = null
    var entry: FocusRequester? = null
    var navigation: FocusRequester? = null
    var scope: kotlinx.coroutines.CoroutineScope? = null
    fun candidates(direction: FocusDirection, target: FocusRequester? = null) =
        focusRecoveryChain(current, direction, nodes.values.toList(), target, entry, navigation)
}

private val LocalTvFocusRegion = staticCompositionLocalOf<TvFocusRegion?> { null }
private val observedFocus = java.util.WeakHashMap<FocusRequester, Boolean>()
private val requesterRegions = java.util.WeakHashMap<FocusRequester, TvFocusRegion>()

@Composable
internal fun rememberTvFocusRecovery(): (FocusDirection) -> Boolean {
    val region = LocalTvFocusRegion.current
    return { direction -> recoverFocus(direction, region?.candidates(direction).orEmpty()) }
}

/** Tracks controls that have no explicit route, including Material text buttons. */
fun Modifier.tvFocusTarget(): Modifier = composed {
    val requester = remember { FocusRequester() }
    tvFocusRequester(requester)
}

/** Compose 1.7 returns Unit from requestFocus; the observer supplies the actual result. */
fun recoverFocus(direction: FocusDirection, candidates: List<FocusRequester>): Boolean =
    attemptFocusRecovery(direction, candidates, request = { requester ->
        requester.requestFocus()
        observedFocus[requester] == true
    }, log = PageLog::add)

fun FocusRequester.requestTvFocus(vararg fallback: FocusRequester): Boolean {
    val region = requesterRegions[this]
    return recoverFocus(FocusDirection.Enter, listOf(this) + fallback +
        (region?.candidates(FocusDirection.Enter) ?: emptyList()))
}

/** Alias this as focusRequester at call sites so every attached requester is observed. */
fun Modifier.tvFocusRequester(requester: FocusRequester): Modifier = composed {
    val region = LocalTvFocusRegion.current
    DisposableEffect(requester, region) {
        if (region != null) requesterRegions[requester] = region
        onDispose {
            val lostCurrent = observedFocus.remove(requester) == true && region?.current == requester
            requesterRegions.remove(requester)
            region?.nodes?.remove(requester)
            if (lostCurrent && region != null) {
                region.current = null
                region.scope?.launch {
                    withFrameNanos { }
                    if (observedFocus[region.current] != true) {
                        recoverFocus(FocusDirection.Next, region.candidates(FocusDirection.Next))
                    }
                }
            }
        }
    }
    this.focusRequester(requester)
        .onGloballyPositioned { coordinates ->
            val center = coordinates.boundsInRoot().center
            region?.nodes?.set(requester, TvFocusNode(requester, center.x, center.y))
        }
        .onFocusChanged {
            observedFocus[requester] = it.hasFocus
            if (it.isFocused) region?.current = requester
        }
}

internal fun Key.focusDirection(): FocusDirection? = when (this) {
    Key.DirectionLeft -> FocusDirection.Left
    Key.DirectionRight -> FocusDirection.Right
    Key.DirectionUp -> FocusDirection.Up
    Key.DirectionDown -> FocusDirection.Down
    else -> null
}

/** Bubble phase: existing explicit routes and value/seek key handlers run first. */
@Composable
fun TvFocusBoundary(
    modifier: Modifier = Modifier,
    entry: FocusRequester? = null,
    navigation: FocusRequester? = null,
    contentAlignment: Alignment = Alignment.TopStart,
    inheritNavigation: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val parent = LocalTvFocusRegion.current
    val region = remember { TvFocusRegion() }
    val rootRequester = remember { FocusRequester() }
    region.entry = entry ?: rootRequester
    region.navigation = navigation ?: parent?.navigation?.takeIf { inheritNavigation }
    region.scope = rememberCoroutineScope()
    CompositionLocalProvider(LocalTvFocusRegion provides region) {
        Box(modifier.tvFocusRequester(rootRequester).tvFocusKeys(region), contentAlignment = contentAlignment, content = content)
    }
}

private fun Modifier.tvFocusKeys(region: TvFocusRegion): Modifier = composed {
    val manager = LocalFocusManager.current
    this.onKeyEvent { event ->
            val direction = event.key.focusDirection()
            if (event.type != KeyEventType.KeyDown || direction == null) false else {
                val moved = attemptFocusRecovery(direction, listOf(direction), manager::moveFocus, PageLog::add)
                if (!moved) {
                    // A boundary with no destination keeps a still-attached current element.
                    if (!recoverFocus(direction, region.candidates(direction))) {
                        recoverFocus(direction, listOfNotNull(region.current))
                    }
                }
                true
            }
    }
}

@Composable
private fun RestoreDialogFocus() {
    val parent = LocalTvFocusRegion.current
    val trigger = remember { parent?.current }
    DisposableEffect(Unit) {
        onDispose {
            parent?.scope?.launch {
                withFrameNanos { }
                recoverFocus(FocusDirection.Enter, listOfNotNull(trigger, parent.entry, parent.navigation))
            }
        }
    }
}

/** Dialog windows have their own region. Disposal restores the actual opener, then its entry. */
@Composable
fun TvFocusDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    RestoreDialogFocus()
    androidx.compose.ui.window.Dialog(onDismissRequest, properties) {
        TvFocusBoundary(inheritNavigation = false) { content() }
    }
}

/** Retains Material's layout and appearance; only the focus boundary/return contract changes. */
@Composable
fun TvFocusAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    containerColor: androidx.compose.ui.graphics.Color = androidx.compose.material3.AlertDialogDefaults.containerColor,
    titleContentColor: androidx.compose.ui.graphics.Color = androidx.compose.material3.AlertDialogDefaults.titleContentColor,
    textContentColor: androidx.compose.ui.graphics.Color = androidx.compose.material3.AlertDialogDefaults.textContentColor,
    properties: DialogProperties = DialogProperties(),
) {
    RestoreDialogFocus()
    val region = remember { TvFocusRegion() }
    val entry = remember { FocusRequester() }
    region.entry = entry
    region.scope = rememberCoroutineScope()
    CompositionLocalProvider(LocalTvFocusRegion provides region) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = onDismissRequest, confirmButton = confirmButton,
            modifier = modifier.tvFocusRequester(entry).tvFocusKeys(region),
            dismissButton = dismissButton, title = title, text = text,
            containerColor = containerColor, titleContentColor = titleContentColor,
            textContentColor = textContentColor, properties = properties,
        )
    }
}

@Composable
fun TvFocusDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: androidx.compose.ui.unit.DpOffset = androidx.compose.ui.unit.DpOffset.Zero,
    properties: androidx.compose.ui.window.PopupProperties = androidx.compose.ui.window.PopupProperties(focusable = true),
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    if (expanded) RestoreDialogFocus()
    val region = remember { TvFocusRegion() }
    val entry = remember { FocusRequester() }
    region.entry = entry
    region.scope = rememberCoroutineScope()
    CompositionLocalProvider(LocalTvFocusRegion provides region) {
        androidx.compose.material3.DropdownMenu(expanded, onDismissRequest,
            modifier = modifier.tvFocusRequester(entry).tvFocusKeys(region), offset = offset,
            properties = properties, content = content)
    }
}
