package dev.kira.browser.remote

import dev.kira.browser.core.BrowserAction
import dev.kira.browser.core.BrowserAgentStatus
import dev.kira.browser.core.BrowserError
import dev.kira.browser.core.BrowserPageSnapshot
import dev.kira.browser.core.BrowserResult
import dev.kira.browser.core.BrowserScreenshot
import dev.kira.browser.core.BrowserSessionPort
import dev.kira.browser.core.BrowserSessionState
import dev.kira.browser.core.BrowserTarget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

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

    private class FakePhoneBrowser : BrowserSessionPort {
        private val _session = MutableStateFlow<BrowserSessionState?>(null)
        override val supported: Boolean = true
        override val session: StateFlow<BrowserSessionState?> = _session.asStateFlow()
        var openCount: Int = 0

        override suspend fun open(url: String, incognito: Boolean, target: BrowserTarget): BrowserResult<BrowserPageSnapshot> {
            openCount += 1
            _session.value = BrowserSessionState(url = url, domain = "example.com", title = "Phone", target = BrowserTarget.PHONE)
            return BrowserResult.Success(
                BrowserPageSnapshot(
                    snapshotId = "p1",
                    url = url,
                    title = "Phone",
                    domain = "example.com",
                    elements = emptyList(),
                    visibleTextExcerpt = "Phone page",
                ),
            )
        }

        override suspend fun snapshot(maxElements: Int): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Unavailable("unused"))

        override suspend fun act(action: BrowserAction): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Unavailable("unused"))

        override suspend fun screenshot(highlightRef: String?): BrowserResult<BrowserScreenshot> =
            BrowserResult.Failure(BrowserError.Unavailable("unused"))

        override suspend fun navigateBack(): BrowserResult<BrowserPageSnapshot> =
            BrowserResult.Failure(BrowserError.Unavailable("unused"))

        override suspend fun close() { _session.value = null }

        override fun presentInteractive(userTakeControl: Boolean) {
            _session.value = _session.value?.copy(sheetOpen = true, userHasControl = userTakeControl)
        }

        override fun dismissInteractive() {
            _session.value = _session.value?.copy(sheetOpen = false)
        }

        override fun setUserControl(active: Boolean) {
            _session.value = _session.value?.copy(userHasControl = active)
        }

        override suspend fun clearPersistentSessionData(): BrowserResult<Unit> = BrowserResult.Success(Unit)
    }

    @Test
    fun daemonOpenEnforcesBlindnessAndCompositeNeverFallsBackOrDropsTakeover() = runTest {
        val transport = FakeTransport { _, method, _ ->
            when (method) {
                "browser.open" -> BrowserResult.Success(
                    buildJsonObject {
                        put("snapshotId", "s1")
                        put("url", "https://bank.example.com/login")
                        put("title", "Sign In")
                        put("domain", "bank.example.com")
                        put("elements", buildJsonArray {})
                        put("visibleTextExcerpt", "Login")
                    },
                )
                "browser.takeover.start" -> BrowserResult.Success(
                    buildJsonObject {
                        put("active", true)
                        put("url", "https://bank.example.com/login")
                        put("title", "Sign In")
                        put("sessionId", 1L)
                        put("viewportWidth", 390)
                        put("viewportHeight", 844)
                    },
                )
                else -> BrowserResult.Failure(BrowserError.Unavailable("unexpected $method"))
            }
        }
        val daemon = DaemonBrowserAdapter(transport, daemonIdProvider = { "d1" })
        val phone = FakePhoneBrowser()
        val composite = CompositeBrowserSessionPort(phoneBrowser = phone, daemonBrowser = daemon)

        assertIs<BrowserResult.Success<*>>(composite.open("https://bank.example.com/login", target = BrowserTarget.AUTO))
        assertIs<BrowserResult.Success<*>>(daemon.startTakeover())
        assertEquals(true, daemon.session.value?.userHasControl)
        assertEquals(true, daemon.session.value?.sheetOpen)

        val rpcCountBefore = transport.calls.size

        // Direct DaemonBrowserAdapter.open must refuse while human takeover is active without hitting RPC.
        val directBlocked = daemon.open("https://other.example.com")
        assertIs<BrowserResult.Failure>(directBlocked)
        assertIs<BrowserError.Policy>(directBlocked.error)
        assertEquals(rpcCountBefore, transport.calls.size)
        assertEquals(BrowserAgentStatus.USER_CONTROL, daemon.session.value?.status)
        assertEquals(true, daemon.session.value?.userHasControl)
        assertEquals(true, daemon.session.value?.sheetOpen)

        // CompositeBrowserSessionPort.open(AUTO) must NOT fall back to phoneBrowser or clear userHasControl/sheetOpen.
        val compositeBlocked = composite.open("https://other.example.com", target = BrowserTarget.AUTO)
        assertIs<BrowserResult.Failure>(compositeBlocked)
        assertEquals(0, phone.openCount)
        assertEquals(BrowserTarget.DAEMON, composite.activeTarget)
        assertEquals(true, daemon.session.value?.userHasControl)
        assertEquals(true, daemon.session.value?.sheetOpen)
        assertEquals(BrowserAgentStatus.USER_CONTROL, daemon.session.value?.status)
    }

    @Test
    fun compositeNeverFallsBackOnDaemonLlmBlindDuringTakeoverError() = runTest {
        val transport = FakeTransport { _, method, _ ->
            when (method) {
                "browser.open" -> BrowserResult.Failure(BrowserError.Unknown("LlmBlindDuringTakeover: human takeover active"))
                else -> BrowserResult.Failure(BrowserError.Unavailable("unexpected $method"))
            }
        }
        val daemon = DaemonBrowserAdapter(transport, daemonIdProvider = { "d1" })
        val phone = FakePhoneBrowser()
        val composite = CompositeBrowserSessionPort(phoneBrowser = phone, daemonBrowser = daemon)

        val res = composite.open("https://bank.example.com/login", target = BrowserTarget.AUTO)
        assertIs<BrowserResult.Failure>(res)
        assertEquals(0, phone.openCount)
        assertEquals(BrowserTarget.DAEMON, composite.activeTarget)
    }

    @Test
    fun compositeForwardsExtendedRpcsAndStopsRemoteTakeoverOnPhoneHandoff() = runTest {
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
                "browser.wait_for",
                "browser.batch",
                "browser.dom_query",
                "browser.network_log",
                "browser.cookie_status",
                -> BrowserResult.Success(buildJsonObject { put("rpc", method) })
                "browser.takeover.start" -> BrowserResult.Success(
                    buildJsonObject {
                        put("active", true)
                        put("url", "https://example.com/webauthn")
                        put("title", "Passkey")
                        put("sessionId", 7L)
                    },
                )
                "browser.takeover.stop" -> BrowserResult.Success(buildJsonObject { put("stopped", true) })
                else -> BrowserResult.Failure(BrowserError.Unavailable("unexpected $method"))
            }
        }
        val daemon = DaemonBrowserAdapter(transport, daemonIdProvider = { "d1" })
        val phone = FakePhoneBrowser()
        val composite = CompositeBrowserSessionPort(phoneBrowser = phone, daemonBrowser = daemon)

        assertIs<BrowserResult.Success<*>>(composite.open("https://example.com", target = BrowserTarget.AUTO))
        assertIs<BrowserResult.Success<JsonObject>>(composite.waitFor(buildJsonObject { put("text", "Ready") }))
        assertIs<BrowserResult.Success<JsonObject>>(composite.batch(buildJsonObject { put("steps", buildJsonArray {}) }))
        assertIs<BrowserResult.Success<JsonObject>>(composite.domQuery(buildJsonObject { put("selector", "main") }))
        assertIs<BrowserResult.Success<JsonObject>>(composite.networkLog(buildJsonObject { put("limit", 10) }))
        assertIs<BrowserResult.Success<JsonObject>>(composite.cookieStatus(buildJsonObject { put("domain", "example.com") }))

        val methods = transport.calls.map { it.first }
        assertTrue("browser.wait_for" in methods)
        assertTrue("browser.batch" in methods)
        assertTrue("browser.dom_query" in methods)
        assertTrue("browser.network_log" in methods)
        assertTrue("browser.cookie_status" in methods)

        // Start takeover then hand off to phone: remote screencast must be stopped via browser.takeover.stop.
        assertIs<BrowserResult.Success<*>>(daemon.startTakeover())
        val handoff = composite.continueOnPhone("https://example.com/webauthn")
        assertIs<BrowserResult.Success<*>>(handoff)
        assertTrue("browser.takeover.stop" in transport.calls.map { it.first })
        assertFalse(daemon.session.value?.userHasControl == true)
        assertEquals(BrowserTarget.PHONE, composite.activeTarget)
        assertEquals(1, phone.openCount)
    }
}
