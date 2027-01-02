package dev.kira.browser.core

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BrowserSecretsStoreTest {
    private class FakeVault : BrowserSecretVault {
        val data = mutableMapOf<String, ByteArray>()
        var lastPutArray: ByteArray? = null
        var lastGetArray: ByteArray? = null
        override suspend fun put(key: String, secret: ByteArray) {
            lastPutArray = secret
            data[key] = secret.copyOf()
        }
        override suspend fun get(key: String): ByteArray? {
            val copy = data[key]?.copyOf()
            lastGetArray = copy
            return copy
        }
        override suspend fun delete(key: String) { data.remove(key) }
    }

    private class FakeMetadata(var failOnPut: Boolean = false) : BrowserMetadataStore {
        val map = mutableMapOf<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            if (failOnPut) error("Simulated metadata write failure")
            map[key] = value
        }
    }

    @Test
    fun savesResolvesOnMatchingDomainAndBlocksForeignDomain() = runTest {
        val vault = FakeVault()
        val store = BrowserSecretsStore(FakeMetadata(), vault) { 1_700_000_000_000L }
        val saved = store.save("github_token", "demo-value-123", domain = "https://www.github.com/login", label = "GitHub")
        assertIs<BrowserResult.Success<BrowserSecretEntry>>(saved)
        assertEquals("github.com", saved.value.domain)
        // Encoded secret bytes passed to vault.put must be zeroized after save().
        val putBytes = vault.lastPutArray
        assertTrue(putBytes != null && putBytes.all { it == 0.toByte() })

        val ok = store.resolveForDomain("github_token", "api.github.com")
        assertIs<BrowserResult.Success<String>>(ok)
        assertEquals("demo-value-123", ok.value)
        // Secret bytes returned from vault.get must be zeroized after resolveForDomain().
        val getBytes = vault.lastGetArray
        assertTrue(getBytes != null && getBytes.all { it == 0.toByte() })

        val blocked = store.resolveForDomain("github_token", "evil-github.com")
        assertIs<BrowserResult.Failure>(blocked)
        assertIs<BrowserError.Policy>(blocked.error)

        store.delete("github_token")
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun saveRollsBackVaultAndZeroizesBytesWhenMetadataWriteFails() = runTest {
        val vault = FakeVault()
        val metadata = FakeMetadata(failOnPut = true)
        val store = BrowserSecretsStore(metadata, vault) { 1_700_000_000_000L }

        val res = store.save("demo_entry", "demo-value-456", domain = "example.com")
        assertIs<BrowserResult.Failure>(res)
        assertIs<BrowserError.Storage>(res.error)
        // Vault entry must be rolled back so no orphaned secret remains.
        assertTrue(vault.data.isEmpty())
        // Encoded secret bytes must still be zeroized on error.
        val putBytes = vault.lastPutArray
        assertTrue(putBytes != null && putBytes.all { it == 0.toByte() })
    }
}
