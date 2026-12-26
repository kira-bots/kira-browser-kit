package dev.kira.browser.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BrowserSecretsStoreTest {
    private class FakeVault : BrowserSecretVault {
        val data = mutableMapOf<String, ByteArray>()
        override suspend fun put(key: String, secret: ByteArray) { data[key] = secret.copyOf() }
        override suspend fun get(key: String): ByteArray? = data[key]?.copyOf()
        override suspend fun delete(key: String) { data.remove(key) }
    }

    private class FakeMetadata : BrowserMetadataStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) { map[key] = value }
    }

    @Test
    fun savesResolvesOnMatchingDomainAndBlocksForeignDomain() = runTest {
        val store = BrowserSecretsStore(FakeMetadata(), FakeVault()) { 1_700_000_000_000L }
        val saved = store.save("github_token", "demo-value-123", domain = "https://www.github.com/login", label = "GitHub")
        assertIs<BrowserResult.Success<BrowserSecretEntry>>(saved)
        assertEquals("github.com", saved.value.domain)

        val ok = store.resolveForDomain("github_token", "api.github.com")
        assertIs<BrowserResult.Success<String>>(ok)
        assertEquals("demo-value-123", ok.value)

        val blocked = store.resolveForDomain("github_token", "evil-github.com")
        assertIs<BrowserResult.Failure>(blocked)
        assertIs<BrowserError.Policy>(blocked.error)

        store.delete("github_token")
        assertTrue(store.list().isEmpty())
    }
}
