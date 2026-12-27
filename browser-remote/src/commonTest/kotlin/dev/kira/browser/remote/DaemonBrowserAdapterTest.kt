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

    @Test
    fun repeatedTakeoverStartPollStopCyclesNeverFreezeOrLeakControl() = runTest {
        var screencastRunning = false
        var frameSeq = 0L
        val transport = FakeTransport { _, method, _ ->
            when (method) {
                "browser.open" -> BrowserResult.Success(
                    buildJsonObject {
                        put("snapshotId", "s1")
                        put("url", "https://x.com/home")
                        put("title", "Home / X")
                        put("domain", "x.com")
                        put("elements", buildJsonArray {})
                        put("visibleTextExcerpt", "Feed")
                    },
                )
                "browser.takeover.start" -> {
                    screencastRunning = true
                    frameSeq++
                    BrowserResult.Success(
                        buildJsonObject {
                            put("active", true)
                            put("url", "https://x.com/home")
                            put("title", "Home / X")
                            put("sessionId", frameSeq)
                            put("viewportWidth", 390)
                            put("viewportHeight", 844)
                        },
                    )
                }
                "browser.takeover.frame" -> BrowserResult.Success(
                    buildJsonObject {
                        put("active", screencastRunning)
                        put("url", "https://x.com/home")
                        put("title", "Home / X")
                        put("sessionId", ++frameSeq)
                        put("viewportWidth", 390)
                        put("viewportHeight", 844)
                    },
                )
                "browser.takeover.stop" -> {
                    screencastRunning = false
                    BrowserResult.Success(buildJsonObject { put("stopped", true) })
                }
                "browser.snapshot" -> BrowserResult.Success(
                    buildJsonObject {
                        put("snapshotId", "s2")
                        put("url", "https://x.com/home")
                        put("title", "Home / X")
                        put("domain", "x.com")
                        put("elements", buildJsonArray {})
                        put("visibleTextExcerpt", "Resumed")
                    },
                )
                else -> BrowserResult.Failure(BrowserError.Unavailable("unexpected $method"))
            }
        }
        val adapter = DaemonBrowserAdapter(transport, daemonIdProvider = { "d1" })
        assertIs<BrowserResult.Success<*>>(adapter.open("https://x.com/home"))

        // Stress test 10 back-to-back Take Control -> Poll -> Hand Back -> Snapshot cycles.
        repeat(10) {
            val started = adapter.startTakeover(quality = 55, maxWidth = 640, mobile = true)
            assertIs<BrowserResult.Success<RemoteTakeoverFrame>>(started)
            assertEquals(true, adapter.session.value?.userHasControl)
            assertEquals(true, adapter.session.value?.sheetOpen)

            val frame = adapter.pollTakeoverFrame(ackSessionId = started.value.frameSessionId)
            assertIs<BrowserResult.Success<RemoteTakeoverFrame>>(frame)

            val stopped = adapter.stopTakeover()
            assertIs<BrowserResult.Success<Unit>>(stopped)
            assertEquals(false, adapter.session.value?.userHasControl)
            assertEquals(false, adapter.session.value?.sheetOpen)
            assertEquals(false, screencastRunning)

            // LLM access must immediately resume without deadlock or stale blindness.
            val resumed = adapter.snapshot()
            assertIs<BrowserResult.Success<*>>(resumed)
        }
    }
}
