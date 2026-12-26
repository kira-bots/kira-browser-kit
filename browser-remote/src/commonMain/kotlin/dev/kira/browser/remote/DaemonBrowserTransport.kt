package dev.kira.browser.remote

import dev.kira.browser.core.BrowserResult
import kotlinx.serialization.json.JsonObject

/**
 * Minimal transport SPI for [DaemonBrowserAdapter], decoupling Tier 2 remote `kira-cdp` browser RPCs
 * from any specific relay, daemon client, or networking stack.
 */
interface DaemonBrowserTransport {
    val supported: Boolean

    suspend fun callRpc(
        daemonId: String,
        method: String,
        params: JsonObject,
    ): BrowserResult<JsonObject>
}
