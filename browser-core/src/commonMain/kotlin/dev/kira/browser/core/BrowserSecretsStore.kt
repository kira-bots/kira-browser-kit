package dev.kira.browser.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class BrowserSecretEntry(
    val key: String,
    val domain: String = "",
    val label: String = "",
    val createdAt: Long = 0L,
)

data class PendingBrowserSecretRequest(
    val chatId: String,
    val secretKey: String,
    val domain: String,
    val reason: String,
    val ref: String? = null,
    val snapshotId: String? = null,
)

/** Hardware-backed secret vault SPI (e.g. iOS Keychain, Android Keystore, Desktop secret service). */
interface BrowserSecretVault {
    suspend fun put(key: String, secret: ByteArray)

    suspend fun get(key: String): ByteArray?

    suspend fun delete(key: String)
}

/** Non-sensitive key-value metadata store SPI (e.g. settings table). */
interface BrowserMetadataStore {
    fun get(key: String): String?

    fun put(key: String, value: String)
}

/**
 * Hardware-backed encrypted credentials vault for the live browser.
 *
 * - Metadata (`key`, optional `domain`, `label`, `createdAt`) is stored in [metadataStore] (zero secret values).
 * - Secret values live exclusively inside [vault] under `browser/<key>` and are injected directly at the
 *   browser execution layer, never entering chat text, LLM context, or logs.
 */
class BrowserSecretsStore(
    private val metadataStore: BrowserMetadataStore,
    private val vault: BrowserSecretVault,
    private val nowMillis: () -> Long,
) {
    private val lock = BrowserLock()
    private val json = Json { ignoreUnknownKeys = true }
    private val listSerializer = ListSerializer(BrowserSecretEntry.serializer())

    private val _pendingRequest = MutableStateFlow<PendingBrowserSecretRequest?>(null)
    val pendingRequest: StateFlow<PendingBrowserSecretRequest?> = _pendingRequest.asStateFlow()

    fun list(): List<BrowserSecretEntry> = lock.withLock { readIndex() }

    suspend fun save(
        rawKey: String,
        secretValue: String,
        domain: String = "",
        label: String = "",
    ): BrowserResult<BrowserSecretEntry> {
        val key = normalizeKey(rawKey)
        if (key.isEmpty()) {
            return BrowserResult.Failure(BrowserError.InvalidRequest("Secret key must contain letters, digits, _ or -"))
        }
        if (secretValue.isEmpty()) {
            return BrowserResult.Failure(BrowserError.InvalidRequest("Secret value cannot be empty"))
        }
        val cleanDomain = normalizeDomain(domain)
        val entry = BrowserSecretEntry(
            key = key,
            domain = cleanDomain,
            label = label.trim().ifBlank { key },
            createdAt = nowMillis(),
        )
        val secretBytes = secretValue.encodeToByteArray()
        var vaultWritten = false
        return try {
            vault.put(vaultKey(key), secretBytes)
            vaultWritten = true
            lock.withLock {
                val updated = readIndex().filterNot { it.key.equals(key, ignoreCase = true) } + entry
                metadataStore.put(INDEX_SETTING_KEY, json.encodeToString(listSerializer, updated))
            }
            BrowserResult.Success(entry)
        } catch (e: CancellationException) {
            if (vaultWritten) {
                withContext(NonCancellable) { runCatching { vault.delete(vaultKey(key)) } }
            }
            throw e
        } catch (err: Throwable) {
            if (vaultWritten) {
                withContext(NonCancellable) { runCatching { vault.delete(vaultKey(key)) } }
            }
            BrowserResult.Failure(BrowserError.Storage(err.message ?: "Failed to store browser secret"))
        } finally {
            secretBytes.fill(0)
        }
    }

    fun getEntry(rawKey: String): BrowserSecretEntry? {
        val key = normalizeKey(rawKey)
        if (key.isEmpty()) return null
        return lock.withLock { readIndex().firstOrNull { it.key.equals(key, ignoreCase = true) } }
    }

    suspend fun resolveForDomain(rawKey: String, currentPageDomain: String): BrowserResult<String> {
        val key = normalizeKey(rawKey)
        if (key.isEmpty()) {
            return BrowserResult.Failure(BrowserError.InvalidRequest("Invalid secret key"))
        }
        val entry = getEntry(key)
            ?: return BrowserResult.Failure(BrowserError.InvalidRequest("Browser secret '$key' is not saved in the vault"))
        if (entry.domain.isNotBlank() && !domainMatches(currentPageDomain, entry.domain)) {
            return BrowserResult.Failure(
                BrowserError.Policy(
                    "Secret '${entry.key}' is restricted to '${entry.domain}' and cannot be injected on '$currentPageDomain'",
                ),
            )
        }
        return try {
            val bytes = vault.get(vaultKey(entry.key))
                ?: return BrowserResult.Failure(BrowserError.Storage("Secret '${entry.key}' missing from device vault"))
            val decoded = try {
                bytes.decodeToString()
            } finally {
                bytes.fill(0)
            }
            BrowserResult.Success(decoded)
        } catch (e: CancellationException) {
            throw e
        } catch (err: Throwable) {
            BrowserResult.Failure(BrowserError.Storage(err.message ?: "Failed to read browser secret"))
        }
    }

    suspend fun delete(rawKey: String) {
        val key = normalizeKey(rawKey)
        if (key.isEmpty()) return
        try {
            vault.delete(vaultKey(key))
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            // Proceed to remove index entry even if platform keystore already lacked the key.
        }
        lock.withLock {
            val updated = readIndex().filterNot { it.key.equals(key, ignoreCase = true) }
            metadataStore.put(INDEX_SETTING_KEY, json.encodeToString(listSerializer, updated))
        }
    }

    fun requestSecret(request: PendingBrowserSecretRequest) {
        _pendingRequest.value = request
    }

    fun clearPendingRequest(secretKey: String? = null) {
        val cur = _pendingRequest.value ?: return
        if (secretKey == null || cur.secretKey.equals(normalizeKey(secretKey), ignoreCase = true)) {
            _pendingRequest.value = null
        }
    }

    private fun readIndex(): List<BrowserSecretEntry> {
        val raw = metadataStore.get(INDEX_SETTING_KEY) ?: return emptyList()
        return runCatching { json.decodeFromString(listSerializer, raw) }.getOrDefault(emptyList())
    }

    companion object {
        const val INDEX_SETTING_KEY: String = "browser.secrets.index"

        fun normalizeKey(raw: String): String =
            raw.trim().lowercase().replace(Regex("[^a-z0-9._-]"), "_").trim('_').take(64)

        fun normalizeDomain(raw: String): String =
            raw.trim()
                .lowercase()
                .replace('\u3002', '.')
                .replace('\uFF0E', '.')
                .replace('\uFF61', '.')
                .removePrefix("https://")
                .removePrefix("http://")
                .substringBefore('/')
                .substringBefore(':')
                .removePrefix("www.")
                .trim('.')

        fun domainMatches(pageDomain: String, allowedDomain: String): Boolean {
            val page = normalizeDomain(pageDomain)
            val allowed = normalizeDomain(allowedDomain)
            if (allowed.isEmpty()) return true
            if (page.isEmpty()) return false
            return page == allowed || page.endsWith(".$allowed")
        }

        private fun vaultKey(normalizedKey: String): String = "browser/$normalizedKey"
    }
}
