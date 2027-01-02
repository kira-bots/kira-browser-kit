package dev.kira.browser.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Color palette for [RemoteBrowserCanvas] and [LiveBrowserBar], allowing any host theme to style them. */
@Immutable
data class BrowserUiColors(
    val surface: Color = Color(0xFF101318),
    val surfaceElevated: Color = Color(0xFF181C24),
    val surfaceVariant: Color = Color(0xFF222834),
    val borderSubtle: Color = Color(0x33FFFFFF),
    val primary: Color = Color(0xFF3B82F6),
    val onPrimary: Color = Color(0xFFFFFFFF),
    val onSurface: Color = Color(0xFFF3F4F6),
    val onSurfaceVariant: Color = Color(0xFF9CA3AF),
    val success: Color = Color(0xFF22C55E),
    val warning: Color = Color(0xFFF59E0B),
    val danger: Color = Color(0xFFEF4444),
)

/** Localized strings for [RemoteBrowserCanvas] and [LiveBrowserBar] (defaults to clean English). */
@Immutable
data class BrowserUiStrings(
    val liveBrowserTitle: String = "Live browser",
    val statusLoading: String = "Loading",
    val statusBrowsing: String = "Browsing",
    val statusWaitingApproval: String = "Waiting for approval",
    val statusUserControl: String = "You have control",
    val statusError: String = "Error",
    val targetPhone: String = "Phone",
    val targetDaemon: String = "Workspace",
    val targetDaemonFmt: (String) -> String = { label -> "Workspace · $label" },
    val takeControl: String = "Take control",
    val returnControl: String = "Done",
    val closeSession: String = "Close browser",
    val syncToWorkspace: String = "Sync to workspace",
    val syncingToWorkspace: String = "Syncing…",
    val syncToWorkspaceCd: String = "Sync browser session to workspace",
    val takeoverUnavailable: String = "Live takeover unavailable",
    val humanControlBadge: String = "Human control · AI paused",
    val passkeyTitle: String = "Passkey detected",
    val passkeyBody: String = "Passkeys require Bluetooth proximity. Continue on your phone to sign in securely.",
    val continueOnPhone: String = "Continue on phone",
    val reasonPassword: String = "Password field detected — enter credentials privately.",
    val reasonPayment: String = "Payment field detected — review and complete manually.",
    val reasonOtp: String = "Verification code requested — enter code manually.",
    val reasonCaptcha: String = "CAPTCHA detected — complete verification manually.",
    val canvasContentDescription: String = "Remote browser live screen",
    val waitingForFrame: String = "Waiting for frame…",
    val textPlaceholder: String = "Type text to send…",
    val passwordPlaceholder: String = "Enter password (masked)…",
    val maskToggleCd: String = "Toggle password masking",
    val sendText: String = "Send",
    val keyBackspace: String = "Backspace",
    val keyTab: String = "Tab",
    val keyEnter: String = "Enter",
    val doneHandBack: String = "Done — Hand Back",
    val viewportMobile: String = "Mobile",
    val viewportDesktop: String = "Desktop",
)

val DefaultBrowserUiColors: BrowserUiColors = BrowserUiColors()
val DefaultBrowserUiStrings: BrowserUiStrings = BrowserUiStrings()
