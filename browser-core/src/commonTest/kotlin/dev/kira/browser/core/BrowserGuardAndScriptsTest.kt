package dev.kira.browser.core


import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BrowserGuardAndScriptsTest {

    @Test
    fun urlGuardAllowsPublicHttpsUrls() {
        val ok = BrowserUrlGuard.validate("https://example.com/shop/item?id=42")
        val allowed = assertIs<BrowserUrlCheck.Allowed>(ok)
        assertEquals("example.com", allowed.origin.host)
        assertEquals("https", allowed.origin.scheme)

        assertIs<BrowserUrlCheck.Allowed>(BrowserUrlGuard.validate("https://1.1.1.1/dns-query"))
        val unwrapped = assertIs<BrowserUrlCheck.Allowed>(
            BrowserUrlGuard.validate("x-safari-https://redirect.x.com/i/flow/login?foo=1"),
        )
        assertEquals("https://redirect.x.com/i/flow/login?foo=1", unwrapped.normalizedUrl)
        assertEquals("redirect.x.com", unwrapped.origin.host)
    }

    @Test
    fun urlGuardBlocksUnsafeSchemesAndPrivateOrMetadataHosts() {
        val blockedUrls = listOf(
            "http://example.com",
            "file:///etc/passwd",
            "javascript:alert(1)",
            "data:text/html,<script>alert(1)</script>",
            "chrome://settings",
            "https://127.0.0.1/admin",
            "https://localhost:8443/api",
            "https://sub.localhost/api",
            "https://169.254.169.254/latest/meta-data/",
            "https://192.168.1.1/router",
            "https://10.0.0.5/internal",
            "https://172.16.0.1/panel",
            "https://100.64.0.1/cgnat",
            "https://[::1]/loopback",
            "https://[fe80::1]/link-local",
            "https://[fc00::1]/ula",
            "https://printer.local/status",
            "https://metadata.google.internal/",
            "https://intranet/home",
            "https://user:pass@example.com/",
            "https://127.0.0.1\\@example.com/",
        )
        for (url in blockedUrls) {
            assertIs<BrowserUrlCheck.Blocked>(
                BrowserUrlGuard.validate(url),
                "Expected URL to be blocked: $url",
            )
        }
    }

    @Test
    fun actionClassifierDetectsEnAndArIrreversibleLabelsWithoutFalsePositives() {
        val irreversible = listOf(
            "Post",
            "Post Reply",
            "Publish Article",
            "Tweet",
            "Send Message",
            "Buy Now",
            "Pay $19.99",
            "Place Order",
            "Checkout",
            "Purchase",
            "Confirm",
            "Delete Account",
            "Remove Item",
            "Authorize App",
            "Subscribe",
            "Transfer Funds",
            "Book Flight",
            "Submit",
            "نشر",
            "تغريد",
            "إرسال",
            "ارسال الرسالة",
            "شراء الآن",
            "دفع",
            "تأكيد الطلب",
            "حذف الحساب",
            "موافقة",
            "إتمام الشراء",
            "طلب الآن",
        )
        for (label in irreversible) {
            assertTrue(
                BrowserActionClassifier.isIrreversibleLabel(label),
                "Expected irreversible match for: $label",
            )
        }

        val safe = listOf("Bookmark", "Next page", "Search products", "Display settings", "About us", "التالي")
        for (label in safe) {
            assertFalse(
                BrowserActionClassifier.isIrreversibleLabel(label),
                "Expected safe non-irreversible label: $label",
            )
        }
    }

    @Test
    fun snapshotParserRedactsSensitiveFieldsAndEnrichesIrreversibleHints() {
        val raw = """
            {
              "snapshotId": "snap-1",
              "url": "https://shop.example.com/checkout",
              "title": "Checkout",
              "domain": "shop.example.com",
              "elements": [
                {"ref":"e1","role":"textbox","tag":"input","label":"Password","inputType":"password","valuePreview":"supersecret","sensitive":false,"irreversibleHint":false},
                {"ref":"e2","role":"textbox","tag":"input","label":"Card Number","inputType":"cc-number","valuePreview":"4111","sensitive":false,"irreversibleHint":false},
                {"ref":"e3","role":"button","tag":"button","label":"إتمام الشراء","sensitive":false,"irreversibleHint":false}
              ],
              "visibleTextExcerpt": "Review your cart",
              "truncated": false,
              "hasPasswordField": false,
              "hasPaymentField": false,
              "scrollPercent": 15
            }
        """.trimIndent()

        val parsed = BrowserJsScripts.parseSnapshotJson(raw)
        assertNotNull(parsed)
        assertTrue(parsed.hasPasswordField)
        assertTrue(parsed.hasPaymentField)
        assertEquals("[REDACTED]", parsed.elements[0].valuePreview)
        assertTrue(parsed.elements[0].sensitive)
        assertEquals("[REDACTED]", parsed.elements[1].valuePreview)
        assertTrue(parsed.elements[1].sensitive)
        assertTrue(parsed.elements[2].irreversibleHint)
    }

    @Test
    fun jsScriptsIncludeSafetyRedactionModalPriorityAndGenerousBudget() {
        val snapJs = BrowserJsScripts.snapshotScript(
            "snap-9",
            BrowserSnapshotOptions(
                maxElements = 80,
                offset = 10,
                query = "tweet",
                selector = "[role=\"dialog\"]",
            ),
        )
        assertTrue(snapJs.contains("[REDACTED]"))
        assertTrue(snapJs.contains("data-kira-ref"))
        assertTrue(snapJs.contains(BrowserJsScripts.MAX_SNAPSHOT_CHARS.toString()))
        assertTrue(snapJs.contains("findActiveModal"))
        assertTrue(snapJs.contains("isOccludedByModal"))
        assertTrue(snapJs.contains("hasHardHiddenAncestor"))
        assertTrue(snapJs.contains("hasAriaHiddenAncestor"))
        assertTrue(snapJs.contains("collectRoots"))
        assertTrue(snapJs.contains("collectShadowTexts"))
        assertTrue(snapJs.contains("shadowRoot"))
        assertTrue(snapJs.contains("contentDocument"))
        assertTrue(snapJs.contains("display === \"contents\""))
        assertTrue(snapJs.contains("selectorMatched"))
        assertTrue(snapJs.contains("data-testid"))
        assertTrue(snapJs.contains("OFFSET = 10"))
        assertTrue(snapJs.contains("tweet"))
        assertTrue(snapJs.contains("إتمام"))
        assertTrue(snapJs.contains("place\\s+order"))

        val typeJs = BrowserJsScripts.actionScript(BrowserAction.Type("snap-9", "@e1", "hello \"world\"", submit = false))
        assertTrue(typeJs.contains("resolveKiraRef"))
        assertTrue(typeJs.contains("sensitive_field_blocked"))
        assertTrue(typeJs.contains("execCommand(\"insertText\""))
        assertTrue(typeJs.contains("missingSuffix"))
        assertTrue(typeJs.contains("ClipboardEvent"))
        assertTrue(typeJs.contains("hello \\\"world\\\""))

        val keyJs = BrowserJsScripts.actionScript(BrowserAction.PressKey("snap-9", "Control+Enter", "@e1"))
        assertTrue(keyJs.contains("Control+Enter"))
        assertTrue(keyJs.contains("ctrlKey"))

        val focusJs = BrowserJsScripts.actionScript(BrowserAction.Focus("snap-9", "@e2"))
        assertTrue(focusJs.contains("el.focus"))

        val clickJs = BrowserJsScripts.actionScript(BrowserAction.Click("snap-9", "@e3"))
        assertTrue(clickJs.contains("shadowContains"))
        assertTrue(clickJs.contains("deepElementFromPoint"))
        assertTrue(clickJs.contains("shadowRoot.elementFromPoint"))
        assertTrue(clickJs.contains("cur.host"))
    }

    @Test
    fun urlGuardBlocksUts46FullwidthAndIdeographicDotSsrfBypasses() {
        val bypassUrls = listOf(
            "https://sub.localhost\u3002/",
            "https://localhost\u3002/admin",
            "https://metadata.google.internal\u3002/",
            "https://metadata.google.internal\uFF0E/computeMetadata/v1/",
            "https://printer.local\uFF0E/status",
            "https://printer.local\uFF61/status",
            "https://127\u30020\u30020\u30021/admin",
            "https://169\uFF0E254\uFF0E169\uFF0E254/latest/meta-data/",
            "https://example..com/",
            "https://\uFF4C\uFF4F\uFF43\uFF41\uFF4C\uFF48\uFF4F\uFF53\uFF54/admin",
            "https://[::ffff:127.0.0.1]/admin",
            "https://[::ffff:1.1.1.1]/",
        )
        for (url in bypassUrls) {
            assertIs<BrowserUrlCheck.Blocked>(
                BrowserUrlGuard.validate(url),
                "Expected UTS#46 / SSRF URL to be blocked: $url",
            )
        }
    }

    @Test
    fun actionClassifierRequiresHitlForFocusAndActivatingPressKeySpaceReturnEnter() {
        val deleteButton = BrowserRefElement(
            ref = "e1",
            role = "button",
            tag = "button",
            label = "Delete Account",
        )
        val submitInput = BrowserRefElement(
            ref = "e2",
            role = "button",
            tag = "input",
            label = "Go",
            inputType = "submit",
        )
        val passwordInput = BrowserRefElement(
            ref = "e3",
            role = "textbox",
            tag = "input",
            label = "Password",
            inputType = "password",
        )
        val searchBox = BrowserRefElement(
            ref = "e4",
            role = "searchbox",
            tag = "input",
            label = "Search",
            inputType = "search",
        )
        val benignTextBox = BrowserRefElement(
            ref = "e5",
            role = "textbox",
            tag = "input",
            label = "Notes",
            inputType = "text",
        )
        val normalSnapshot = BrowserPageSnapshot(
            snapshotId = "s1",
            url = "https://example.com/settings",
            title = "Settings",
            domain = "example.com",
            elements = listOf(deleteButton, submitInput, searchBox, benignTextBox),
            visibleTextExcerpt = "Settings",
        )
        val passwordSnapshot = normalSnapshot.copy(hasPasswordField = true)

        // Focusing irreversible or sensitive elements must trigger HITL / takeover.
        val focusDelete = BrowserActionClassifier.classify(BrowserAction.Focus("s1", "e1"), deleteButton, normalSnapshot, false)
        assertTrue(focusDelete.requiresCommitApproval)
        assertFalse(focusDelete.requiresUserTakeover)

        val focusSubmit = BrowserActionClassifier.classify(BrowserAction.Focus("s1", "e2"), submitInput, normalSnapshot, false)
        assertTrue(focusSubmit.requiresCommitApproval)

        val focusPassword = BrowserActionClassifier.classify(BrowserAction.Focus("s1", "e3"), passwordInput, passwordSnapshot, false)
        assertTrue(focusPassword.requiresCommitApproval)
        assertTrue(focusPassword.requiresUserTakeover)

        val focusBenign = BrowserActionClassifier.classify(BrowserAction.Focus("s1", "e5"), benignTextBox, normalSnapshot, false)
        assertFalse(focusBenign.requiresCommitApproval)
        assertFalse(focusBenign.requiresUserTakeover)

        // Activating keys (Space, " ", Return, Enter, modifier combos) with null ref or on commit controls require HITL.
        for (key in listOf("Space", " ", "Return", "Control+Return", "Enter", "Control+Enter", "Shift+Space")) {
            val noRef = BrowserActionClassifier.classify(BrowserAction.PressKey("s1", key, ref = null), null, normalSnapshot, false)
            assertTrue(noRef.requiresCommitApproval, "Expected HITL commit approval for PressKey('$key', ref=null)")

            val onSubmit = BrowserActionClassifier.classify(BrowserAction.PressKey("s1", key, ref = "e2"), submitInput, normalSnapshot, false)
            assertTrue(onSubmit.requiresCommitApproval, "Expected HITL commit approval for PressKey('$key', ref=submit)")

            val onPasswordPage = BrowserActionClassifier.classify(BrowserAction.PressKey("s1", key, ref = null), null, passwordSnapshot, false)
            assertTrue(onPasswordPage.requiresCommitApproval, "Expected HITL commit approval for PressKey('$key') on password page")
            assertTrue(onPasswordPage.requiresUserTakeover, "Expected takeover for PressKey('$key', ref=null) on password page")
        }

        // Benign navigation keys and Enter on a searchbox remain allowed without HITL.
        for (navKey in listOf("Escape", "Tab", "ArrowDown")) {
            val nav = BrowserActionClassifier.classify(BrowserAction.PressKey("s1", navKey, ref = null), null, normalSnapshot, false)
            assertFalse(nav.requiresCommitApproval, "Expected no HITL for nav key $navKey")
        }
        val enterSearch = BrowserActionClassifier.classify(BrowserAction.PressKey("s1", "Enter", ref = "e4"), searchBox, normalSnapshot, false)
        assertFalse(enterSearch.requiresCommitApproval)
    }
}
