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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.window.DialogProperties
import com.lumina.tv.diag.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import com.lumina.tv.ui.theme.glass.liquidGlass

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

/** One diagnostic per consecutive direction/failure; new attachment errors are never suppressed. */
private object FocusRecoveryDiagnostics {
    private var lastDirection: FocusDirection? = null
    private var lastExceptions: List<String> = emptyList()
    private var lastLog: ((String) -> Unit)? = null

    @Synchronized fun record(direction: FocusDirection, exceptions: List<String>, message: String, log: (String) -> Unit) {
        if (direction == lastDirection && exceptions == lastExceptions && log == lastLog) return
        lastDirection = direction
        lastExceptions = exceptions
        lastLog = log
        log(message)
    }

    @Synchronized fun recovered() {
        lastDirection = null
        lastExceptions = emptyList()
        lastLog = null
    }
}

/** Shared, device-independent failure contract. Diagnostics are opt-in; never clear current focus. */
internal fun <T> attemptFocusRecovery(
    direction: FocusDirection, candidates: List<T>, request: (T) -> Boolean,
    log: ((String) -> Unit)? = null,
): Boolean {
    val failures = log?.let { mutableListOf<String>() }
    val exceptions = log?.let { mutableListOf<String>() }
    for ((index, candidate) in candidates.distinct().withIndex()) {
        try {
            if (request(candidate)) {
                if (log != null) {
                    if (!exceptions.isNullOrEmpty()) {
                        FocusRecoveryDiagnostics.record(direction, exceptions,
                            "tvFocus direction=$direction ${failures.orEmpty().joinToString("; ")}; recovered candidate=$index", log)
                    }
                    FocusRecoveryDiagnostics.recovered()
                }
                return true
            }
            failures?.add("candidate=$index rejected")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: IllegalStateException) {
            if (log != null) {
                val detail = "IllegalStateException: ${failure.message}"
                exceptions?.add(detail)
                failures?.add("candidate=$index unattached: $detail")
            }
        }
    }
    if (log != null) {
        FocusRecoveryDiagnostics.record(direction, exceptions.orEmpty(),
            "tvFocus direction=$direction ${failures.orEmpty().joinToString("; ")}; exhausted; retaining current focus", log)
    }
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
    }, log = attachmentFailureLog)

// Routine rejections stay silent, including in debug builds. Keep real attachment failures
// in AppLog's debug channel without taking any of PageLog's 20 slots.
private val attachmentFailureLog: (String) -> Unit = { message ->
    if ("IllegalStateException:" in message) AppLog.debug(message)
}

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

/** Registers recovery targets; Compose and page focusProperties own directional navigation. */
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
        Box(modifier.tvFocusRequester(rootRequester), contentAlignment = contentAlignment, content = content)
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
            modifier = modifier.tvFocusRequester(entry).liquidGlass(
                shape = androidx.compose.material3.AlertDialogDefaults.shape, tint = containerColor),
            dismissButton = dismissButton, title = title, text = text,
            containerColor = androidx.compose.ui.graphics.Color.Transparent, tonalElevation = androidx.compose.ui.unit.Dp(0f), titleContentColor = titleContentColor,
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
            modifier = modifier.tvFocusRequester(entry).liquidGlass(), offset = offset,
            containerColor = androidx.compose.ui.graphics.Color.Transparent, tonalElevation = androidx.compose.ui.unit.Dp(0f),
            properties = properties, content = content)
    }
}
