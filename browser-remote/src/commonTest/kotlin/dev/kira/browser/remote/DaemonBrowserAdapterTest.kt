package dev.kira.browser.remote

import dev.kira.browser.core.BrowserAction
import dev.kira.browser.core.BrowserAgentStatus
import dev.kira.browser.core.BrowserError
import dev.kira.browser.core.BrowserResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class DaemonBrowserAdapterTest {
    private class FakeTransport(
        private val handler: (String, String, JsonObject) -> BrowserResult<JsonObject>,
    ) : DaemonBrowserTransport {
        override val supported: Boolean = true
        val calls = mutableListOf<Pair<String, JsonObject>>()
        override suspend fun callRpc(daemonId: String, method: String, params: JsonObject): BrowserResult<JsonObject> {
            calls += method to params
            return handler(daemonId, method, params)
        }
    }

    @Test
    fun openSnapshotAndHumanControlBlindness() = runTest {
        val transport = FakeTransport { _, method, _ ->
            when (method) {
                "browser.open" -> BrowserResult.Success(
                    buildJsonObject {
                        put("snapshotId", "s1")
                        put("url", "https://example.com")
                        put("title", "Example")
                        put("domain", "example.com")
                        put("elements", buildJsonArray {})
                        put("visibleTextExcerpt", "Hello")
                    },
                )
                else -> BrowserResult.Failure(BrowserError.Unavailable("unexpected $method"))
            }
        }
        val adapter = DaemonBrowserAdapter(transport, daemonIdProvider = { "d1" })
        val opened = adapter.open("https://example.com")
        assertIs<BrowserResult.Success<*>>(opened)
        assertEquals("https://example.com", adapter.session.value?.url)

        adapter.setUserControl(true)
        assertEquals(BrowserAgentStatus.USER_CONTROL, adapter.session.value?.status)
        val blocked = adapter.act(BrowserAction.Click("s1", "@e1"))
        assertIs<BrowserResult.Failure>(blocked)
        assertIs<BrowserError.Policy>(blocked.error)
    }
}
