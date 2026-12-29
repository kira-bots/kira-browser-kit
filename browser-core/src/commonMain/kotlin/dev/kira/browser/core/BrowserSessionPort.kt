package dev.kira.browser.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Which browser execution tier handles an interactive web session. */
enum class BrowserTarget(val wire: String) {
    AUTO("auto"),
    PHONE("phone"),
    DAEMON("daemon"),
}

enum class BrowserAgentStatus(val wire: String) {
    IDLE("idle"),
    LOADING("loading"),
    BROWSING("browsing"),
    WAITING_APPROVAL("waiting_approval"),
    USER_CONTROL("user_control"),
    ERROR("error"),
}

data class BrowserSessionState(
    val url: String,
    val domain: String,
    val title: String,
    val loading: Boolean = false,
    val status: BrowserAgentStatus = BrowserAgentStatus.IDLE,
    val target: BrowserTarget = BrowserTarget.PHONE,
    val userHasControl: Boolean = false,
    val sheetOpen: Boolean = false,
    val incognito: Boolean = false,
    val lastStepLabel: String? = null,
    val daemonId: String? = null,
    val ownerChatId: String? = null,
)

@Serializable
data class BrowserRefElement(
    val ref: String,
    val role: String,
    val tag: String,
    val label: String,
    val inputType: String? = null,
    val valuePreview: String? = null,
    val disabled: Boolean = false,
    val checked: Boolean? = null,
    val sensitive: Boolean = false,
    val irreversibleHint: Boolean = false,
    val testId: String? = null,
    val expanded: Boolean? = null,
    val inModal: Boolean = false,
    val frameDepth: Int = 0,
    val inShadowDom: Boolean = false,
)

@Serializable
data class BrowserSnapshotDiagnostics(
    val rawCandidates: Int = 0,
    val droppedAriaHidden: Int = 0,
    val droppedZeroRect: Int = 0,
    val droppedOccluded: Int = 0,
    val iframesTraversed: Int = 0,
    val shadowRootsTraversed: Int = 0,
    val crossOriginIframes: Int = 0,
    val ariaHiddenFallbackUsed: Boolean = false,
)

@Serializable
data class BrowserSnapshotOptions(
    val maxElements: Int = 80,
    val offset: Int = 0,
    val batch: Int? = null,
    val query: String? = null,
    val selector: String? = null,
)

@Serializable
data class BrowserPageSnapshot(
    val snapshotId: String,
    val url: String,
    val title: String,
    val domain: String,
    val elements: List<BrowserRefElement>,
    val visibleTextExcerpt: String,
    val truncated: Boolean = false,
    val hasPasswordField: Boolean = false,
    val hasPaymentField: Boolean = false,
    val scrollPercent: Int = 0,
    val activeModalTitle: String? = null,
    val totalElements: Int = 0,
    val offset: Int = 0,
    val batch: Int = 1,
    val totalBatches: Int = 1,
    val batchIndex: List<String> = emptyList(),
    val selectorMatched: Boolean? = null,
    val matchedRoots: Int? = null,
    val diagnostics: BrowserSnapshotDiagnostics? = null,
    val target: String? = null,
    val sessionHealth: String? = null,
    val fallbackNote: String? = null,
    val actionVerdict: String? = null,
    val urlChanged: Boolean? = null,
    val domMutated: Boolean? = null,
    val dialogOpened: Boolean? = null,
    val occludedBy: String? = null,
)

sealed interface BrowserAction {
    data class Click(val snapshotId: String, val ref: String) : BrowserAction

    data class Type(val snapshotId: String, val ref: String, val text: String, val submit: Boolean = false) : BrowserAction

    data class Select(val snapshotId: String, val ref: String, val value: String) : BrowserAction

    data class Scroll(val direction: String, val pixels: Int = 600) : BrowserAction

    data class PressEnter(val snapshotId: String, val ref: String) : BrowserAction

    data class PressKey(val snapshotId: String, val key: String, val ref: String? = null) : BrowserAction

    data class Focus(val snapshotId: String, val ref: String) : BrowserAction

    data class Wait(val millis: Int = 500) : BrowserAction
}

data class BrowserScreenshot(
    val mimeType: String,
    val bytes: ByteArray,
    val width: Int,
    val height: Int,
) {
    override fun equals(other: Any?): Boolean =
        other is BrowserScreenshot &&
            mimeType == other.mimeType &&
            width == other.width &&
            height == other.height &&
            bytes.contentEquals(other.bytes)

    override fun hashCode(): Int {
        var result = mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        result = 31 * result + width
        result = 31 * result + height
        return result
    }
}

@Serializable
data class ExportedBrowserCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val secure: Boolean = true,
    val httpOnly: Boolean = false,
    val sameSite: String? = null,
    val expires: Double? = null,
)

@Serializable
data class ExportedBrowserSession(
    val url: String,
    val domain: String,
    val cookies: List<ExportedBrowserCookie> = emptyList(),
    val localStorage: Map<String, String> = emptyMap(),
)

@Serializable
data class SyncedCookieDiagnostic(
    val name: String,
    val domain: String,
    val httpOnly: Boolean = false,
    val secure: Boolean = false,
    val sameSite: String? = null,
)

@Serializable
data class BrowserSessionSyncResult(
    val synced: Boolean,
    val domain: String,
    val cookiesApplied: Int,
    val localStorageApplied: Int,
    val verifiedInCdpJar: Int = 0,
    val hasAuthCookies: Boolean = false,
    val cookieNamesApplied: List<SyncedCookieDiagnostic> = emptyList(),
)

/**
 * Unified SPI for both Tier 1 on-device live browser (`WKWebView` / Android `WebView`) and Tier 2
 * authenticated server browser (`kira-cdp`).
 */
interface BrowserSessionPort {
    val supported: Boolean
    val session: StateFlow<BrowserSessionState?>

    suspend fun open(
        url: String,
        incognito: Boolean = false,
        target: BrowserTarget = BrowserTarget.AUTO,
    ): BrowserResult<BrowserPageSnapshot>

    suspend fun snapshot(maxElements: Int = 80): BrowserResult<BrowserPageSnapshot>

    suspend fun snapshot(options: BrowserSnapshotOptions): BrowserResult<BrowserPageSnapshot> =
        snapshot(options.maxElements)

    suspend fun act(action: BrowserAction): BrowserResult<BrowserPageSnapshot>

    /** Executes an action that already passed explicit user HITL approval. */
    suspend fun actApproved(action: BrowserAction): BrowserResult<BrowserPageSnapshot> = act(action)

    /** Releases hidden WebView/CDP resources when idle or backgrounded while preserving cookies/storage. */
    suspend fun hibernateIfIdle(idleMillis: Long = 150_000L, force: Boolean = false) = Unit

    suspend fun screenshot(highlightRef: String? = null): BrowserResult<BrowserScreenshot>

    suspend fun navigateBack(): BrowserResult<BrowserPageSnapshot>

    suspend fun close()

    fun presentInteractive(userTakeControl: Boolean)

    fun dismissInteractive()

    fun setUserControl(active: Boolean)

    /** Associates the currently active live browser session with [chatId] so it does not leak across chats. */
    fun setOwnerChatId(chatId: String?) = Unit

    /** Exports domain-scoped cookies + localStorage for encrypted sync to a remote server browser. */
    suspend fun exportSessionForSync(domainOverride: String? = null): BrowserResult<ExportedBrowserSession> =
        BrowserResult.Failure(BrowserError.Policy("Browser session export is not supported on this platform"))

    /** Waits for a selector, text, URL fragment, or dialog condition before snapshotting. */
    suspend fun waitFor(params: JsonObject): BrowserResult<JsonObject> =
        BrowserResult.Failure(BrowserError.Policy("browser_wait_for is only supported on daemon browser sessions"))

    /** Executes an ordered batch of browser actions with optional stop-on-no-change. */
    suspend fun batch(params: JsonObject): BrowserResult<JsonObject> =
        BrowserResult.Failure(BrowserError.Policy("browser_batch is only supported on daemon browser sessions"))

    /** Runs a read-only CSS selector query returning redacted element metadata. */
    suspend fun domQuery(params: JsonObject): BrowserResult<JsonObject> =
        BrowserResult.Failure(BrowserError.Policy("browser_dom_query is only supported on daemon browser sessions"))

    /** Reads the strictly redacted recent XHR/Fetch/Document network log. */
    suspend fun networkLog(params: JsonObject): BrowserResult<JsonObject> =
        BrowserResult.Failure(BrowserError.Policy("browser_network_log is only supported on daemon browser sessions"))

    /** Reads strictly redacted cookie metadata (names/domains/expiry, zero values). */
    suspend fun cookieStatus(params: JsonObject): BrowserResult<JsonObject> =
        BrowserResult.Failure(BrowserError.Policy("browser_cookie_status is only supported on daemon browser sessions"))

    suspend fun clearPersistentSessionData(): BrowserResult<Unit>

    object Unsupported : BrowserSessionPort {
        private val empty = MutableStateFlow<BrowserSessionState?>(null)
        override val supported: Boolean = false
        override val session: StateFlow<BrowserSessionState?> = empty.asStateFlow()

        override suspend fun open(url: String, incognito: Boolean, target: BrowserTarget): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Policy("Live browser is not available on this platform"))

        override suspend fun snapshot(maxElements: Int): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Policy("Live browser is not available on this platform"))

        override suspend fun act(action: BrowserAction): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Policy("Live browser is not available on this platform"))

        override suspend fun screenshot(highlightRef: String?): BrowserResult<BrowserScreenshot> =
            BrowserResult.Failure(BrowserError.Policy("Live browser is not available on this platform"))

        override suspend fun navigateBack(): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Policy("Live browser is not available on this platform"))

        override suspend fun close() = Unit

        override fun presentInteractive(userTakeControl: Boolean) = Unit

        override fun dismissInteractive() = Unit

        override fun setUserControl(active: Boolean) = Unit

        override suspend fun clearPersistentSessionData(): BrowserResult<Unit> = BrowserResult.Success(Unit)
    }
}
