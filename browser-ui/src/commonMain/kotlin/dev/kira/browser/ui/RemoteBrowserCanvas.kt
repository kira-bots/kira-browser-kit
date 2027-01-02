@file:OptIn(ExperimentalLayoutApi::class)

package dev.kira.browser.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.TimeSource

private val CanvasFrameShape = RoundedCornerShape(16.dp)
private val BannerCardShape = RoundedCornerShape(14.dp)
private val CanvasPillShape = RoundedCornerShape(999.dp)

private class CanvasSizeHolder(var value: IntSize = IntSize.Zero)

private class FrameDispatchTracker(
    var lastSeq: Long = -1L,
    var lastBytes: ByteArray? = null,
)

/**
 * Computes the safe next `draftText` when input masking transitions.
 * Never unmasks a typed password: transitioning `maskInput` from `true` to `false` always clears `draftText`.
 */
internal fun resolveDraftTextOnMaskTransition(
    currentDraftText: String,
    wasMasked: Boolean,
    nextMasked: Boolean,
): String = if (wasMasked && !nextMasked) "" else currentDraftText

enum class RemoteViewportMode(val cssWidth: Int, val cssHeight: Int) {
    MOBILE(cssWidth = 390, cssHeight = 844),
    DESKTOP(cssWidth = 1280, cssHeight = 800),
}

enum class RemoteTakeoverReasonUi {
    PASSWORD,
    PAYMENT,
    OTP,
    CAPTCHA,
}

@Immutable
data class CssPoint(val x: Double, val y: Double)

@Immutable
data class CssScrollDelta(val deltaX: Double, val deltaY: Double)

@Immutable
data class RemoteBrowserCanvasUiState(
    val url: String,
    val title: String = "",
    val daemonLabel: String? = null,
    val frameSeq: Long = 0L,
    val jpegBytes: ByteArray? = null,
    val viewportWidthCss: Int = RemoteViewportMode.MOBILE.cssWidth,
    val viewportHeightCss: Int = RemoteViewportMode.MOBILE.cssHeight,
    val viewportMode: RemoteViewportMode = RemoteViewportMode.MOBILE,
    val passwordFieldFocused: Boolean = false,
    val passkeyDetected: Boolean = false,
    val takeoverReason: RemoteTakeoverReasonUi? = null,
) {
    override fun equals(other: Any?): Boolean =
        other is RemoteBrowserCanvasUiState &&
            url == other.url &&
            title == other.title &&
            daemonLabel == other.daemonLabel &&
            frameSeq == other.frameSeq &&
            viewportWidthCss == other.viewportWidthCss &&
            viewportHeightCss == other.viewportHeightCss &&
            viewportMode == other.viewportMode &&
            passwordFieldFocused == other.passwordFieldFocused &&
            passkeyDetected == other.passkeyDetected &&
            takeoverReason == other.takeoverReason &&
            (
                jpegBytes === other.jpegBytes ||
                    (frameSeq > 0L && frameSeq == other.frameSeq && jpegBytes?.size == other.jpegBytes?.size) ||
                    (
                        jpegBytes != null &&
                            other.jpegBytes != null &&
                            jpegBytes.size == other.jpegBytes.size &&
                            jpegBytes.contentEquals(other.jpegBytes)
                        )
                )

    override fun hashCode(): Int {
        var result = url.hashCode()
        result = 31 * result + title.hashCode()
        result = 31 * result + (daemonLabel?.hashCode() ?: 0)
        result = 31 * result + frameSeq.hashCode()
        result = 31 * result + viewportWidthCss
        result = 31 * result + viewportHeightCss
        result = 31 * result + viewportMode.hashCode()
        result = 31 * result + passwordFieldFocused.hashCode()
        result = 31 * result + passkeyDetected.hashCode()
        result = 31 * result + (takeoverReason?.hashCode() ?: 0)
        return result
    }
}

@Stable
interface RemoteBrowserCallbacks {
    fun onTap(cssX: Double, cssY: Double)
    fun onScroll(cssX: Double, cssY: Double, deltaX: Double, deltaY: Double)
    fun onInsertText(text: String)
    fun onKey(key: String)
    fun onToggleViewport(mode: RemoteViewportMode)
    fun onContinueOnPhone(url: String)
    fun onDoneHandBack()
}

/**
 * Maps a canvas pointer tap into CSS viewport coordinates accounting for `ContentScale.Fit`
 * letterboxing/pillarboxing. Returns `null` if the canvas or viewport is empty or tap is outside the frame.
 */
fun mapCanvasPointToCssViewport(
    tap: Offset,
    canvasSize: IntSize,
    viewportWidthCss: Int,
    viewportHeightCss: Int,
): CssPoint? {
    if (canvasSize.width <= 0 || canvasSize.height <= 0 || viewportWidthCss <= 0 || viewportHeightCss <= 0) {
        return null
    }
    val cw = canvasSize.width.toDouble()
    val ch = canvasSize.height.toDouble()
    val vw = viewportWidthCss.toDouble()
    val vh = viewportHeightCss.toDouble()
    val scale = min(cw / vw, ch / vh)
    val drawnW = vw * scale
    val drawnH = vh * scale
    val offsetX = (cw - drawnW) / 2.0
    val offsetY = (ch - drawnH) / 2.0
    val localX = tap.x.toDouble() - offsetX
    val localY = tap.y.toDouble() - offsetY
    if (localX < 0.0 || localY < 0.0 || localX > drawnW || localY > drawnH) return null
    return CssPoint(
        x = (localX / scale).coerceIn(0.0, vw),
        y = (localY / scale).coerceIn(0.0, vh),
    )
}

/** Converts a touch drag delta on the fitted canvas into CSS wheel scroll deltas (natural touch scroll). */
fun mapCanvasDragToCssScroll(
    dragAmount: Offset,
    canvasSize: IntSize,
    viewportWidthCss: Int,
    viewportHeightCss: Int,
): CssScrollDelta {
    if (canvasSize.width <= 0 || canvasSize.height <= 0 || viewportWidthCss <= 0 || viewportHeightCss <= 0) {
        return CssScrollDelta(0.0, 0.0)
    }
    val scale = min(
        canvasSize.width.toDouble() / viewportWidthCss.toDouble(),
        canvasSize.height.toDouble() / viewportHeightCss.toDouble(),
    ).coerceAtLeast(0.01)
    return CssScrollDelta(
        deltaX = -dragAmount.x.toDouble() / scale,
        deltaY = -dragAmount.y.toDouble() / scale,
    )
}

/**
 * Standalone interactive mobile takeover canvas for Tier 2 `kira-cdp` server browser sessions.
 * Retains strictly a single decoded [ImageBitmap] in memory and pauses/blinds the AI while active.
 */
@Composable
fun RemoteBrowserCanvas(
    state: RemoteBrowserCanvasUiState,
    callbacks: RemoteBrowserCallbacks,
    modifier: Modifier = Modifier,
    colors: BrowserUiColors = DefaultBrowserUiColors,
    strings: BrowserUiStrings = DefaultBrowserUiStrings,
) {
    val canvasSizeHolder = remember { CanvasSizeHolder() }
    var draftText by remember { mutableStateOf("") }
    var maskInput by remember { mutableStateOf(state.passwordFieldFocused) }
    LaunchedEffect(state.passwordFieldFocused) {
        draftText = resolveDraftTextOnMaskTransition(
            currentDraftText = draftText,
            wasMasked = maskInput,
            nextMasked = state.passwordFieldFocused,
        )
        maskInput = state.passwordFieldFocused
    }
    DisposableEffect(Unit) {
        onDispose { draftText = "" }
    }

    val latestCallbacksState = rememberUpdatedState(callbacks)
    val latestUrlState = rememberUpdatedState(state.url)
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    val onToggleViewport = remember {
        { mode: RemoteViewportMode -> latestCallbacksState.value.onToggleViewport(mode) }
    }
    val onContinueOnPhone = remember {
        { latestCallbacksState.value.onContinueOnPhone(latestUrlState.value) }
    }
    val onTapViewport = remember(focusManager, keyboardController) {
        { x: Double, y: Double ->
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            latestCallbacksState.value.onTap(x, y)
        }
    }
    val onScrollViewport = remember {
        { x: Double, y: Double, dx: Double, dy: Double ->
            latestCallbacksState.value.onScroll(x, y, dx, dy)
        }
    }
    val onDraftTextChange = remember {
        { next: String -> draftText = next }
    }
    val onToggleMask = remember {
        {
            val next = !maskInput
            draftText = resolveDraftTextOnMaskTransition(
                currentDraftText = draftText,
                wasMasked = maskInput,
                nextMasked = next,
            )
            maskInput = next
        }
    }
    val onSubmitDraft = remember {
        {
            val payload = draftText
            if (payload.isNotEmpty()) {
                draftText = ""
                latestCallbacksState.value.onInsertText(payload)
            }
        }
    }
    val onKeyPress = remember {
        { key: String -> latestCallbacksState.value.onKey(key) }
    }
    val onDoneClick = remember(focusManager, keyboardController) {
        {
            draftText = ""
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
            latestCallbacksState.value.onDoneHandBack()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.surface)
            .windowInsetsPadding(
                WindowInsets.statusBars
                    .union(WindowInsets.displayCutout)
                    .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RemoteBrowserHeaderBar(
            daemonLabel = state.daemonLabel,
            viewportMode = state.viewportMode,
            colors = colors,
            strings = strings,
            onToggleViewport = onToggleViewport,
        )

        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = state.url,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().testTag("remote_browser_url"),
            )
        }

        if (state.passkeyDetected) {
            RemoteBrowserPasskeyBanner(
                colors = colors,
                strings = strings,
                onContinueOnPhone = onContinueOnPhone,
            )
        }

        state.takeoverReason?.let { reason ->
            val reasonText = when (reason) {
                RemoteTakeoverReasonUi.PASSWORD -> strings.reasonPassword
                RemoteTakeoverReasonUi.PAYMENT -> strings.reasonPayment
                RemoteTakeoverReasonUi.OTP -> strings.reasonOtp
                RemoteTakeoverReasonUi.CAPTCHA -> strings.reasonCaptcha
            }
            Text(
                text = reasonText,
                fontSize = 12.sp,
                color = colors.warning,
                modifier = Modifier.fillMaxWidth().testTag("remote_browser_reason_hint"),
            )
        }

        RemoteBrowserViewportSurface(
            frameSeq = state.frameSeq,
            jpegBytes = state.jpegBytes,
            viewportWidthCss = state.viewportWidthCss,
            viewportHeightCss = state.viewportHeightCss,
            canvasSizeHolder = canvasSizeHolder,
            colors = colors,
            strings = strings,
            onTap = onTapViewport,
            onScroll = onScrollViewport,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        RemoteBrowserInputBar(
            draftText = draftText,
            onDraftTextChange = onDraftTextChange,
            maskInput = maskInput,
            onToggleMask = onToggleMask,
            onSubmit = onSubmitDraft,
            colors = colors,
            strings = strings,
        )

        RemoteBrowserKeyStrip(
            colors = colors,
            strings = strings,
            onKey = onKeyPress,
        )

        Button(
            onClick = onDoneClick,
            shape = CanvasPillShape,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("remote_browser_done_btn"),
        ) {
            Text(strings.doneHandBack, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RemoteBrowserHeaderBar(
    daemonLabel: String?,
    viewportMode: RemoteViewportMode,
    colors: BrowserUiColors,
    strings: BrowserUiStrings,
    onToggleViewport: (RemoteViewportMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetBadgeText = daemonLabel?.takeIf { it.isNotBlank() }?.let(strings.targetDaemonFmt)
        ?: strings.targetDaemon
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        BrowserBadgePill(
            text = targetBadgeText,
            fg = colors.primary,
            bg = colors.primary.copy(alpha = 0.16f),
            showDot = false,
            modifier = Modifier.testTag("remote_browser_target_badge"),
        )
        BrowserBadgePill(
            text = strings.humanControlBadge,
            fg = colors.warning,
            bg = colors.warning.copy(alpha = 0.16f),
            showDot = true,
            modifier = Modifier.testTag("remote_browser_blind_badge"),
        )
        ViewportModeToggle(
            mode = viewportMode,
            colors = colors,
            strings = strings,
            onSelect = onToggleViewport,
        )
    }
}

@Composable
private fun RemoteBrowserPasskeyBanner(
    colors: BrowserUiColors,
    strings: BrowserUiStrings,
    onContinueOnPhone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(BannerCardShape)
            .background(colors.surfaceElevated)
            .border(1.dp, colors.primary.copy(alpha = 0.35f), BannerCardShape)
            .padding(12.dp)
            .testTag("remote_browser_passkey_banner"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = strings.passkeyTitle,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = strings.passkeyBody,
            fontSize = 12.sp,
            color = colors.onSurfaceVariant,
        )
        Button(
            onClick = onContinueOnPhone,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.testTag("remote_browser_continue_phone_btn"),
        ) {
            Text(strings.continueOnPhone, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RemoteBrowserViewportSurface(
    frameSeq: Long,
    jpegBytes: ByteArray?,
    viewportWidthCss: Int,
    viewportHeightCss: Int,
    canvasSizeHolder: CanvasSizeHolder,
    colors: BrowserUiColors,
    strings: BrowserUiStrings,
    onTap: (Double, Double) -> Unit,
    onScroll: (Double, Double, Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val frameChannel = remember { Channel<ByteArray>(Channel.CONFLATED) }
    val dispatchTracker = remember { FrameDispatchTracker() }
    val activeBitmapState = remember { mutableStateOf<ImageBitmap?>(null) }

    SideEffect {
        val bytes = jpegBytes
        if (frameSeq != dispatchTracker.lastSeq || bytes !== dispatchTracker.lastBytes) {
            dispatchTracker.lastSeq = frameSeq
            dispatchTracker.lastBytes = bytes
            if (bytes != null && bytes.isNotEmpty()) {
                frameChannel.trySend(bytes)
            } else if (frameSeq == 0L && bytes == null) {
                activeBitmapState.value = null
            }
        }
    }
    LaunchedEffect(frameChannel) {
        for (bytes in frameChannel) {
            val decoded = withContext(Dispatchers.Default) { decodeJpegToImageBitmap(bytes) }
            // Retain the last valid frame on malformed/empty payloads to prevent loading spinner flicker.
            if (decoded != null) {
                activeBitmapState.value = decoded
            }
        }
    }
    DisposableEffect(frameChannel) {
        onDispose {
            frameChannel.close()
            activeBitmapState.value = null
        }
    }

    val latestOnTap by rememberUpdatedState(onTap)
    val latestOnScroll by rememberUpdatedState(onScroll)
    Box(
        modifier = modifier
            .clip(CanvasFrameShape)
            .background(colors.surfaceVariant)
            .border(1.dp, colors.borderSubtle, CanvasFrameShape)
            .onSizeChanged { canvasSizeHolder.value = it }
            .semantics { contentDescription = strings.canvasContentDescription }
            .testTag("remote_browser_canvas")
            .pointerInput(viewportWidthCss, viewportHeightCss) {
                detectTapGestures { offset ->
                    mapCanvasPointToCssViewport(
                        tap = offset,
                        canvasSize = canvasSizeHolder.value,
                        viewportWidthCss = viewportWidthCss,
                        viewportHeightCss = viewportHeightCss,
                    )?.let { pt -> latestOnTap(pt.x, pt.y) }
                }
            }
            .pointerInput(viewportWidthCss, viewportHeightCss) {
                var accDx = 0.0
                var accDy = 0.0
                var lastAnchor = CssPoint(viewportWidthCss / 2.0, viewportHeightCss / 2.0)
                var lastFlushMark = TimeSource.Monotonic.markNow()
                fun flushAccumulatedScroll() {
                    if (accDx != 0.0 || accDy != 0.0) {
                        latestOnScroll(lastAnchor.x, lastAnchor.y, accDx, accDy)
                        accDx = 0.0
                        accDy = 0.0
                        lastFlushMark = TimeSource.Monotonic.markNow()
                    }
                }
                detectDragGestures(
                    onDragStart = {
                        accDx = 0.0
                        accDy = 0.0
                        lastFlushMark = TimeSource.Monotonic.markNow()
                    },
                    onDragEnd = { flushAccumulatedScroll() },
                    onDragCancel = {
                        accDx = 0.0
                        accDy = 0.0
                    },
                ) { change, dragAmount ->
                    change.consume()
                    lastAnchor = mapCanvasPointToCssViewport(
                        tap = change.position,
                        canvasSize = canvasSizeHolder.value,
                        viewportWidthCss = viewportWidthCss,
                        viewportHeightCss = viewportHeightCss,
                    ) ?: CssPoint(viewportWidthCss / 2.0, viewportHeightCss / 2.0)
                    val delta = mapCanvasDragToCssScroll(
                        dragAmount = dragAmount,
                        canvasSize = canvasSizeHolder.value,
                        viewportWidthCss = viewportWidthCss,
                        viewportHeightCss = viewportHeightCss,
                    )
                    accDx += delta.deltaX
                    accDy += delta.deltaY
                    if (lastFlushMark.elapsedNow().inWholeMilliseconds >= 150L) {
                        flushAccumulatedScroll()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val hasFrame by remember { derivedStateOf { activeBitmapState.value != null } }
        if (hasFrame) {
            RemoteBrowserFrameCanvas(
                bitmapState = activeBitmapState,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    color = colors.primary,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(24.dp),
                )
                Text(
                    text = strings.waitingForFrame,
                    fontSize = 12.sp,
                    color = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RemoteBrowserFrameCanvas(
    bitmapState: State<ImageBitmap?>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val bmp = bitmapState.value ?: return@Canvas
        if (bmp.width <= 0 || bmp.height <= 0 || size.width <= 0f || size.height <= 0f) return@Canvas
        val scale = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
        val dstW = (bmp.width * scale).roundToInt().coerceAtLeast(1)
        val dstH = (bmp.height * scale).roundToInt().coerceAtLeast(1)
        val dstX = ((size.width - dstW) / 2f).roundToInt()
        val dstY = ((size.height - dstH) / 2f).roundToInt()
        drawImage(
            image = bmp,
            dstOffset = IntOffset(dstX, dstY),
            dstSize = IntSize(dstW, dstH),
            filterQuality = FilterQuality.Medium,
        )
    }
}

@Composable
private fun RemoteBrowserInputBar(
    draftText: String,
    onDraftTextChange: (String) -> Unit,
    maskInput: Boolean,
    onToggleMask: () -> Unit,
    onSubmit: () -> Unit,
    colors: BrowserUiColors,
    strings: BrowserUiStrings,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        OutlinedTextField(
            value = draftText,
            onValueChange = onDraftTextChange,
            placeholder = {
                Text(
                    if (maskInput) strings.passwordPlaceholder else strings.textPlaceholder,
                    fontSize = 13.sp,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            singleLine = true,
            visualTransformation = if (maskInput) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (maskInput) KeyboardType.Password else KeyboardType.Text,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { onSubmit() }),
            trailingIcon = {
                TextButton(
                    onClick = onToggleMask,
                    modifier = Modifier
                        .semantics { contentDescription = strings.maskToggleCd }
                        .testTag("remote_browser_mask_toggle"),
                ) {
                    Text(
                        text = if (maskInput) "•••" else "Aa",
                        fontSize = 12.sp,
                        color = if (maskInput) colors.warning else colors.onSurfaceVariant,
                    )
                }
            },
            modifier = Modifier.weight(1f).testTag("remote_browser_text_input"),
        )
        Button(
            enabled = draftText.isNotEmpty(),
            onClick = onSubmit,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.testTag("remote_browser_insert_btn"),
        ) {
            Text(strings.sendText, fontSize = 13.sp)
        }
    }
}

@Composable
private fun RemoteBrowserKeyStrip(
    colors: BrowserUiColors,
    strings: BrowserUiStrings,
    onKey: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        OutlinedButton(
            onClick = { onKey("Backspace") },
            modifier = Modifier.testTag("remote_browser_key_backspace"),
        ) { Text(strings.keyBackspace, fontSize = 12.sp, color = colors.onSurface) }
        OutlinedButton(
            onClick = { onKey("Tab") },
            modifier = Modifier.testTag("remote_browser_key_tab"),
        ) { Text(strings.keyTab, fontSize = 12.sp, color = colors.onSurface) }
        OutlinedButton(
            onClick = { onKey("Enter") },
            modifier = Modifier.testTag("remote_browser_key_enter"),
        ) { Text(strings.keyEnter, fontSize = 12.sp, color = colors.onSurface) }
    }
}

@Composable
private fun BrowserBadgePill(
    text: String,
    fg: Color,
    bg: Color,
    showDot: Boolean,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CanvasPillShape)
            .background(bg)
            .border(1.dp, fg.copy(alpha = 0.28f), CanvasPillShape)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (showDot) {
            Box(Modifier.size(6.dp).clip(CircleShape).background(fg))
        }
        Text(text = text, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
    }
}

@Composable
private fun ViewportModeToggle(
    mode: RemoteViewportMode,
    colors: BrowserUiColors,
    strings: BrowserUiStrings,
    onSelect: (RemoteViewportMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(CanvasPillShape)
            .background(colors.surfaceVariant)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ViewportChip(
            label = strings.viewportMobile,
            selected = mode == RemoteViewportMode.MOBILE,
            colors = colors,
            tag = "remote_browser_viewport_mobile",
            onClick = { onSelect(RemoteViewportMode.MOBILE) },
        )
        ViewportChip(
            label = strings.viewportDesktop,
            selected = mode == RemoteViewportMode.DESKTOP,
            colors = colors,
            tag = "remote_browser_viewport_desktop",
            onClick = { onSelect(RemoteViewportMode.DESKTOP) },
        )
    }
}

@Composable
private fun ViewportChip(
    label: String,
    selected: Boolean,
    colors: BrowserUiColors,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(CanvasPillShape)
            .background(if (selected) colors.primary else colors.surfaceVariant)
            .semantics { this.selected = selected }
            .clickable(role = Role.Tab, onClick = onClick)
            .heightIn(min = 34.dp)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        )
    }
}
