package dev.kira.browser.core

/** Parsed canonical origin (`scheme://host:port`). */
data class BrowserOrigin(
    val scheme: String,
    val host: String,
    val port: Int,
) {
    init {
        require(scheme == scheme.lowercase()) { "scheme must be lowercase" }
        require(host.isNotEmpty() && host == canonicalHost(host)) { "host must be canonical" }
        require(port in 1..65_535) { "port out of range" }
    }

    override fun toString(): String {
        val h = if (':' in host) "[$host]" else host
        return "$scheme://$h:$port"
    }

    companion object {
        fun canonicalHost(host: String): String =
            host.trim()
                .removePrefix("[")
                .removeSuffix("]")
                .replace('\u3002', '.') // UTS#46 ideographic full stop 。
                .replace('\uFF0E', '.') // UTS#46 fullwidth full stop ．
                .replace('\uFF61', '.') // UTS#46 halfwidth ideographic full stop ｡
                .trimEnd('.')
                .lowercase()

        fun parseHttps(rawUrl: String): BrowserOrigin? {
            if (!rawUrl.startsWith("https://", ignoreCase = true)) return null
            val rest = rawUrl.substring("https://".length)
            val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
            if (authority.isEmpty() || '@' in authority || '\\' in authority) return null
            val host: String
            val port: Int
            if (authority.startsWith("[")) {
                val closeIdx = authority.indexOf(']')
                if (closeIdx <= 1) return null
                host = canonicalHost(authority.substring(1, closeIdx))
                val tail = authority.substring(closeIdx + 1)
                port = when {
                    tail.isEmpty() -> 443
                    tail.startsWith(":") -> tail.substring(1).toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
                    else -> return null
                }
            } else {
                val colonIdx = authority.lastIndexOf(':')
                if (colonIdx >= 0) {
                    val hostPart = authority.substring(0, colonIdx)
                    val portPart = authority.substring(colonIdx + 1)
                    if (':' in hostPart) return null // unbracketed IPv6
                    host = canonicalHost(hostPart)
                    port = portPart.toIntOrNull()?.takeIf { it in 1..65_535 } ?: return null
                } else {
                    host = canonicalHost(authority)
                    port = 443
                }
            }
            if (host.isEmpty()) return null
            return BrowserOrigin("https", host, port)
        }
    }
}

/** Outcome of validating a URL for the live browser. */
sealed interface BrowserUrlCheck {
    data class Allowed(val normalizedUrl: String, val origin: BrowserOrigin) : BrowserUrlCheck

    data class Blocked(val reason: String) : BrowserUrlCheck
}

internal enum class BrowserAddressClass {
    PUBLIC,
    LOOPBACK,
    PRIVATE,
    LINK_LOCAL,
    SHARED_CGNAT,
    UNSPECIFIED,
    MULTICAST,
    BROADCAST,
    DOCUMENTATION,
    BENCHMARKING,
    UNIQUE_LOCAL,
    RESERVED,
}

internal object BrowserIpClassifier {
    fun parseAndClassify(host: String): BrowserAddressClass? {
        val v4 = parseV4(host)
        if (v4 != null) return classifyV4(v4)
        val v6 = parseV6(host)
        if (v6 != null) return classifyV6(v6)
        return null
    }

    private fun parseV4(text: String): ByteArray? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            if (p.length > 1 && p[0] == '0') return null
            val v = p.toInt()
            if (v > 255) return null
            bytes[i] = v.toByte()
        }
        return bytes
    }

    private fun parseV6(input: String): ByteArray? {
        var text = input.removePrefix("[").removeSuffix("]")
        if (':' !in text) return null
        if ('%' in text) text = text.substringBefore('%')
        val doubleColon = text.indexOf("::")
        if (doubleColon != -1 && text.indexOf("::", doubleColon + 1) != -1) return null
        val head = if (doubleColon == -1) text else text.substring(0, doubleColon)
        val tail = if (doubleColon == -1) "" else text.substring(doubleColon + 2)
        val headWords = parseWords(head) ?: return null
        val tailWords = parseWords(tail) ?: return null
        val total = headWords.size + tailWords.size
        if (doubleColon == -1 && total != 8) return null
        if (doubleColon != -1 && total > 7) return null
        val words = headWords + List(8 - total) { 0 } + tailWords
        val bytes = ByteArray(16)
        for ((i, w) in words.withIndex()) {
            bytes[2 * i] = (w shr 8).toByte()
            bytes[2 * i + 1] = w.toByte()
        }
        return bytes
    }

    private fun parseWords(part: String): List<Int>? {
        if (part.isEmpty()) return emptyList()
        val groups = part.split(':')
        val words = mutableListOf<Int>()
        for ((i, g) in groups.withIndex()) {
            if (i == groups.lastIndex && '.' in g) {
                val v4 = parseV4(g) ?: return null
                words += ((v4[0].toInt() and 0xFF) shl 8) or (v4[1].toInt() and 0xFF)
                words += ((v4[2].toInt() and 0xFF) shl 8) or (v4[3].toInt() and 0xFF)
            } else {
                if (g.isEmpty() || g.length > 4) return null
                words += g.toIntOrNull(16) ?: return null
            }
        }
        return words
    }

    private fun classifyV4(b: ByteArray): BrowserAddressClass {
        val a = b[0].toInt() and 0xFF
        val c = b[1].toInt() and 0xFF
        val d = b[2].toInt() and 0xFF
        return when {
            a == 0 -> BrowserAddressClass.UNSPECIFIED
            a == 10 -> BrowserAddressClass.PRIVATE
            a == 100 && c in 64..127 -> BrowserAddressClass.SHARED_CGNAT
            a == 127 -> BrowserAddressClass.LOOPBACK
            a == 169 && c == 254 -> BrowserAddressClass.LINK_LOCAL
            a == 172 && c in 16..31 -> BrowserAddressClass.PRIVATE
            a == 192 && c == 0 && d == 0 -> BrowserAddressClass.RESERVED
            a == 192 && c == 0 && d == 2 -> BrowserAddressClass.DOCUMENTATION
            a == 192 && c == 88 && d == 99 -> BrowserAddressClass.RESERVED
            a == 192 && c == 168 -> BrowserAddressClass.PRIVATE
            a == 198 && (c == 18 || c == 19) -> BrowserAddressClass.BENCHMARKING
            a == 198 && c == 51 && d == 100 -> BrowserAddressClass.DOCUMENTATION
            a == 203 && c == 0 && d == 113 -> BrowserAddressClass.DOCUMENTATION
            a in 224..239 -> BrowserAddressClass.MULTICAST
            b.all { it == 0xFF.toByte() } -> BrowserAddressClass.BROADCAST
            a >= 240 -> BrowserAddressClass.RESERVED
            else -> BrowserAddressClass.PUBLIC
        }
    }

    private fun classifyV6(b: ByteArray): BrowserAddressClass {
        fun word(i: Int) = ((b[2 * i].toInt() and 0xFF) shl 8) or (b[2 * i + 1].toInt() and 0xFF)
        val firstFiveZero = (0 until 5).all { word(it) == 0 }
        return when {
            b.all { it == 0.toByte() } -> BrowserAddressClass.UNSPECIFIED
            (0 until 7).all { word(it) == 0 } && word(7) == 1 -> BrowserAddressClass.LOOPBACK
            firstFiveZero && word(5) == 0xFFFF -> BrowserAddressClass.RESERVED
            firstFiveZero && word(5) == 0 -> BrowserAddressClass.RESERVED
            word(0) == 0x64 && word(1) == 0xff9b && (2 until 6).all { word(it) == 0 } -> BrowserAddressClass.RESERVED
            word(0) == 0x64 && word(1) == 0xff9b && word(2) == 1 -> BrowserAddressClass.PRIVATE
            word(0) == 0x2001 && word(1) == 0x0db8 -> BrowserAddressClass.DOCUMENTATION
            word(0) == 0x2001 && word(1) < 0x0200 -> BrowserAddressClass.RESERVED
            word(0) == 0x2002 -> BrowserAddressClass.RESERVED
            (word(0) and 0xFE00) == 0xFC00 -> BrowserAddressClass.UNIQUE_LOCAL
            (word(0) and 0xFFC0) == 0xFE80 -> BrowserAddressClass.LINK_LOCAL
            (word(0) and 0xFFC0) == 0xFEC0 -> BrowserAddressClass.PRIVATE
            (word(0) and 0xFF00) == 0xFF00 -> BrowserAddressClass.MULTICAST
            (word(0) and 0xE000) == 0x2000 -> BrowserAddressClass.PUBLIC
            else -> BrowserAddressClass.RESERVED
        }
    }
}

/**
 * Deterministic HTTPS-only & SSRF URL guard for the live browser (Tier 1 on-device WebView/WKWebView).
 */
object BrowserUrlGuard {
    private val CONTROL_CHARS = Regex("""[\u0000-\u001F\u007F]""")
    private val HEX_OR_DEC_LITERAL = Regex("""^(0x[0-9a-f]+|[0-9]+)$""", RegexOption.IGNORE_CASE)

    /** Unwraps iOS Safari redirect wrapper schemes (`x-safari-https://...` -> `https://...`). */
    fun normalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return when {
            trimmed.startsWith("x-safari-https://", ignoreCase = true) ->
                "https://" + trimmed.substring("x-safari-https://".length)
            trimmed.startsWith("x-safari-http://", ignoreCase = true) ->
                "http://" + trimmed.substring("x-safari-http://".length)
            else -> trimmed
        }
    }

    fun validate(rawUrl: String): BrowserUrlCheck {
        val trimmed = normalizeUrl(rawUrl)
        if (trimmed.isEmpty()) return BrowserUrlCheck.Blocked("URL is empty")
        if (CONTROL_CHARS.containsMatchIn(trimmed) || trimmed.any { it.isWhitespace() }) {
            return BrowserUrlCheck.Blocked("URL contains control characters or whitespace")
        }

        val schemeSep = trimmed.indexOf(':')
        if (schemeSep <= 0) return BrowserUrlCheck.Blocked("URL must include https:// scheme")
        val rawScheme = trimmed.substring(0, schemeSep).lowercase()
        if (rawScheme != "https") {
            return BrowserUrlCheck.Blocked("Blocked non-HTTPS scheme: $rawScheme")
        }
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            return BrowserUrlCheck.Blocked("URL must start with https://")
        }

        val afterScheme = trimmed.substring("https://".length)
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if ('\\' in authority) {
            return BrowserUrlCheck.Blocked("URL authority contains disallowed backslash")
        }
        if ('@' in authority) {
            return BrowserUrlCheck.Blocked("URLs with embedded credentials are not allowed")
        }

        val origin = BrowserOrigin.parseHttps(trimmed)
            ?: return BrowserUrlCheck.Blocked("Malformed URL")

        val host = origin.host
        val ipClass = BrowserIpClassifier.parseAndClassify(host)
        if (ipClass != null) {
            if (ipClass != BrowserAddressClass.PUBLIC) {
                return BrowserUrlCheck.Blocked("Blocked non-public IP address ($ipClass): $host")
            }
            return BrowserUrlCheck.Allowed(trimmed, origin)
        }

        blockedHostReason(host)?.let { reason ->
            return BrowserUrlCheck.Blocked("Blocked host ($reason): $host")
        }
        return BrowserUrlCheck.Allowed(trimmed, origin)
    }

    fun isAllowed(rawUrl: String): Boolean = validate(rawUrl) is BrowserUrlCheck.Allowed

    private fun blockedHostReason(host: String): String? = when {
        host.isEmpty() -> "empty host"
        host.startsWith('.') || ".." in host -> "empty label in host"
        host == "localhost" || host.endsWith(".localhost") -> "localhost"
        host.endsWith(".local") -> "mDNS .local host"
        host.endsWith(".internal") -> "internal host"
        host.endsWith(".home.arpa") || host.endsWith(".lan") -> "local-network host"
        host.any { it.code > 0x7F } -> "non-ASCII host"
        '.' !in host -> "single-label host"
        HEX_OR_DEC_LITERAL.matches(host) -> "non-canonical numeric host"
        host.split('.').all { label -> label.isNotEmpty() && HEX_OR_DEC_LITERAL.matches(label) } ->
            "non-canonical numeric IPv4 host"
        host.substringAfterLast('.').let { tld -> tld.all { it.isDigit() } || tld.startsWith("0x") } ->
            "numeric TLD host"
        else -> null
    }
}

/** Result of classifying a live browser action for HITL approval and user takeover safety. */
data class BrowserActionClassification(
    val requiresCommitApproval: Boolean,
    val requiresUserTakeover: Boolean,
    val reason: String? = null,
)

/**
 * Deterministic EN + AR irreversible-action and sensitive-field classifier for live browser control.
 */
object BrowserActionClassifier {
    private fun normalizeArabic(text: String): String {
        val out = StringBuilder(text.length)
        for (ch in text) {
            val mapped = when (ch) {
                in '\u064B'..'\u065F', '\u0670', in '\u06D6'..'\u06ED', '\u0640' -> null
                '\u0622', '\u0623', '\u0625', '\u0671' -> '\u0627'
                '\u0649' -> '\u064A'
                '\u0629' -> '\u0647'
                else -> ch
            } ?: continue
            out.append(mapped.lowercaseChar())
        }
        return out.toString()
    }

    private val EN_IRREVERSIBLE_REGEX = Regex(
        """\b(post|publish|tweet|reply|send|buy|pay|place\s+order|checkout|check\s+out|purchase|confirm|delete|remove|authorize|subscribe|transfer|book|submit)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val AR_IRREVERSIBLE_TERMS = listOf(
        "نشر",
        "تغريد",
        "إرسال",
        "ارسال",
        "شراء",
        "دفع",
        "تأكيد",
        "تاكيد",
        "حذف",
        "موافقة",
        "موافقه",
        "إتمام الشراء",
        "اتمام الشراء",
        "طلب",
    ).map(::normalizeArabic).distinct()

    private val SENSITIVE_INPUT_TYPES = setOf(
        "password",
        "cc-number",
        "cc-csc",
        "cc-exp",
        "cc-exp-month",
        "cc-exp-year",
        "current-password",
        "new-password",
        "one-time-code",
    )

    private val EN_SENSITIVE_LABEL_REGEX = Regex(
        """\b(password|passcode|pin\s*code|cvv|cvc|security\s*code|card\s*number|credit\s*card|debit\s*card|one[\s-]*time[\s-]*code|otp|verification\s*code)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val AR_SENSITIVE_TERMS = listOf(
        "كلمة المرور",
        "كلمه المرور",
        "كلمة السر",
        "كلمه السر",
        "رقم البطاقة",
        "رقم البطاقه",
        "بطاقة ائتمان",
        "بطاقه ائتمان",
        "رمز التحقق",
        "رمز الامان",
        "رمز الأمان",
    ).map(::normalizeArabic).distinct()

    private val BENIGN_NAV_LINK_WORDS = setOf("post", "reply", "share", "publish", "submit")

    private fun containsArabicTerm(normalizedText: String, normalizedTerm: String): Boolean {
        if (' ' in normalizedTerm) return normalizedTerm in normalizedText
        val tokens = normalizedText.split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotEmpty() }
        return tokens.any { tok ->
            tok == normalizedTerm ||
                (tok.length > normalizedTerm.length && tok.startsWith("ال") && tok.substring(2) == normalizedTerm)
        }
    }

    fun isIrreversibleLabel(label: String): Boolean {
        val trimmed = label.trim()
        if (trimmed.isEmpty()) return false
        if (EN_IRREVERSIBLE_REGEX.containsMatchIn(trimmed)) return true
        val normAr = normalizeArabic(trimmed)
        return AR_IRREVERSIBLE_TERMS.any { term -> containsArabicTerm(normAr, term) }
    }

    fun isSensitiveElement(element: BrowserRefElement): Boolean {
        if (element.sensitive) return true
        val inputType = element.inputType?.trim()?.lowercase().orEmpty()
        if (inputType in SENSITIVE_INPUT_TYPES) return true
        val label = element.label.trim()
        if (label.isEmpty()) return false
        if (EN_SENSITIVE_LABEL_REGEX.containsMatchIn(label)) return true
        val normAr = normalizeArabic(label)
        return AR_SENSITIVE_TERMS.any { term -> term in normAr }
    }

    fun isIrreversibleElement(element: BrowserRefElement): Boolean {
        if (element.irreversibleHint) return true
        if (element.inputType.equals("submit", ignoreCase = true)) return true
        val isNavLink = element.role.equals("link", ignoreCase = true) || element.tag.equals("a", ignoreCase = true)
        if (isNavLink) {
            val matches = EN_IRREVERSIBLE_REGEX.findAll(element.label.trim()).map { it.value.lowercase() }.toList()
            if (matches.isNotEmpty() && matches.all { it in BENIGN_NAV_LINK_WORDS }) {
                val normAr = normalizeArabic(element.label.trim())
                if (AR_IRREVERSIBLE_TERMS.none { term -> containsArabicTerm(normAr, term) }) {
                    return false
                }
            }
        }
        return isIrreversibleLabel(element.label)
    }

    /** Enriches every snapshot element with Kotlin-side redaction & irreversible hints as defense-in-depth. */
    fun enrichSnapshot(snapshot: BrowserPageSnapshot): BrowserPageSnapshot {
        var hasPassword = snapshot.hasPasswordField
        var hasPayment = snapshot.hasPaymentField
        val enrichedElements = snapshot.elements.map { el ->
            val sensitive = isSensitiveElement(el)
            val irreversible = isIrreversibleElement(el)
            if (el.inputType.equals("password", ignoreCase = true)) hasPassword = true
            if (sensitive && (el.inputType?.startsWith("cc-", ignoreCase = true) == true ||
                    el.label.contains("card", ignoreCase = true) ||
                    el.label.contains("cvv", ignoreCase = true) ||
                    el.label.contains("بطاقة") ||
                    el.label.contains("بطاقه"))
            ) {
                hasPayment = true
            }
            el.copy(
                sensitive = sensitive,
                valuePreview = if (sensitive) "[REDACTED]" else el.valuePreview,
                irreversibleHint = irreversible,
            )
        }
        return snapshot.copy(
            elements = enrichedElements,
            hasPasswordField = hasPassword,
            hasPaymentField = hasPayment,
        )
    }

    private val SAFE_NAV_KEYS = setOf(
        "escape",
        "tab",
        "arrowdown",
        "arrowup",
        "arrowleft",
        "arrowright",
        "home",
        "end",
        "pageup",
        "pagedown",
    )

    private fun isActivatingKeySpec(keySpec: String): Boolean {
        if (keySpec == " " || keySpec.endsWith("+ ")) return true
        val normalized = keySpec.trim().lowercase()
        if (normalized.isEmpty()) return false
        val mainKey = normalized.substringAfterLast('+').trim()
        return mainKey == "enter" ||
            mainKey == "return" ||
            mainKey == "space" ||
            mainKey == "spacebar"
    }

    fun classify(
        action: BrowserAction,
        targetElement: BrowserRefElement?,
        snapshot: BrowserPageSnapshot?,
        privateDataAccessed: Boolean,
    ): BrowserActionClassification {
        if (action is BrowserAction.Scroll || action is BrowserAction.Wait) {
            return BrowserActionClassification(requiresCommitApproval = false, requiresUserTakeover = false)
        }

        if (action is BrowserAction.Focus) {
            if (targetElement != null && isSensitiveElement(targetElement)) {
                return BrowserActionClassification(
                    requiresCommitApproval = true,
                    requiresUserTakeover = true,
                    reason = "Target element '${targetElement.label.ifBlank { targetElement.ref }}' is a sensitive credential or payment field",
                )
            }
            if (targetElement != null && isIrreversibleElement(targetElement)) {
                return BrowserActionClassification(
                    requiresCommitApproval = true,
                    requiresUserTakeover = false,
                    reason = "Focusing irreversible element '${targetElement.label.ifBlank { targetElement.ref }}' requires approval",
                )
            }
            return BrowserActionClassification(requiresCommitApproval = false, requiresUserTakeover = false)
        }

        if (action is BrowserAction.PressKey) {
            val k = action.key.trim().lowercase()
            if (action.key != " " && k in SAFE_NAV_KEYS) {
                return BrowserActionClassification(requiresCommitApproval = false, requiresUserTakeover = false)
            }
            if (targetElement != null && isSensitiveElement(targetElement)) {
                return BrowserActionClassification(
                    requiresCommitApproval = true,
                    requiresUserTakeover = true,
                    reason = "Target element '${targetElement.label.ifBlank { targetElement.ref }}' is a sensitive credential or payment field",
                )
            }
            if (targetElement != null && isIrreversibleElement(targetElement)) {
                return BrowserActionClassification(
                    requiresCommitApproval = true,
                    requiresUserTakeover = false,
                    reason = "Target element '${targetElement.label.ifBlank { targetElement.ref }}' is an irreversible or form-submission action",
                )
            }
            if (isActivatingKeySpec(action.key)) {
                val isSearch = targetElement?.role.equals("searchbox", ignoreCase = true) ||
                    targetElement?.inputType.equals("search", ignoreCase = true)
                if (!isSearch) {
                    val sensitivePageTakeover = targetElement == null &&
                        snapshot != null &&
                        (snapshot.hasPasswordField || snapshot.hasPaymentField)
                    return BrowserActionClassification(
                        requiresCommitApproval = true,
                        requiresUserTakeover = sensitivePageTakeover,
                        reason = "Pressing '${action.key}' may submit or activate a form control",
                    )
                }
            }
        }

        if (targetElement != null && isSensitiveElement(targetElement)) {
            return BrowserActionClassification(
                requiresCommitApproval = true,
                requiresUserTakeover = true,
                reason = "Target element '${targetElement.label.ifBlank { targetElement.ref }}' is a sensitive credential or payment field",
            )
        }

        if (targetElement != null && isIrreversibleElement(targetElement)) {
            return BrowserActionClassification(
                requiresCommitApproval = true,
                requiresUserTakeover = false,
                reason = "Target element '${targetElement.label.ifBlank { targetElement.ref }}' is an irreversible or form-submission action",
            )
        }

        if (action is BrowserAction.Type && action.submit) {
            return BrowserActionClassification(
                requiresCommitApproval = true,
                requiresUserTakeover = false,
                reason = "Typing with submit=true triggers form submission",
            )
        }

        if (action is BrowserAction.PressEnter) {
            val isSearch = targetElement?.role.equals("searchbox", ignoreCase = true) ||
                targetElement?.inputType.equals("search", ignoreCase = true)
            if (!isSearch) {
                return BrowserActionClassification(
                    requiresCommitApproval = true,
                    requiresUserTakeover = false,
                    reason = "Pressing Enter on a non-search input may submit a form",
                )
            }
        }

        if (privateDataAccessed) {
            return BrowserActionClassification(
                requiresCommitApproval = true,
                requiresUserTakeover = false,
                reason = "Private user data was accessed earlier in this run; explicit approval is required before interacting with external sites",
            )
        }

        if (snapshot != null && (snapshot.hasPasswordField || snapshot.hasPaymentField)) {
            return BrowserActionClassification(
                requiresCommitApproval = false,
                requiresUserTakeover = true,
                reason = if (snapshot.hasPaymentField) {
                    "Page contains a payment field; user takeover is required"
                } else {
                    "Page contains a password field; user takeover is required"
                },
            )
        }

        return BrowserActionClassification(requiresCommitApproval = false, requiresUserTakeover = false)
    }
}
