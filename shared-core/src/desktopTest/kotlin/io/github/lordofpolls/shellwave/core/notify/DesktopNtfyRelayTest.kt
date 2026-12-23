package io.github.lordofpolls.shellwave.core.notify

import io.github.lordofpolls.shellwave.core.ai.HttpExchangeResponse
import io.github.lordofpolls.shellwave.core.crypto.MasterKeyProvider
import io.github.lordofpolls.shellwave.core.crypto.SealedBox
import io.github.lordofpolls.shellwave.core.crypto.VaultCapabilities
import io.github.lordofpolls.shellwave.core.crypto.VaultLockState
import io.github.lordofpolls.shellwave.core.crypto.VaultUnlockMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopNtfyRelayTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeMasterKey : MasterKeyProvider {
        override val capabilities: StateFlow<VaultCapabilities> = MutableStateFlow(
            VaultCapabilities(
                mode = VaultUnlockMode.PORTAL_AUTO_UNLOCK,
                lockState = VaultLockState.UNLOCKED,
            ),
        )

        override suspend fun seal(alias: String, plaintext: ByteArray): SealedBox =
            SealedBox(ByteArray(12) { 0x07 }, plaintext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray())

        override suspend fun unseal(alias: String, box: SealedBox): ByteArray =
            box.ciphertext.map { (it.toInt() xor 0x5A).toByte() }.toByteArray()

        override suspend fun unlockWithPassphrase(passphrase: CharArray): Result<Unit> = Result.success(Unit)
        override fun lock() = Unit
        override fun recordUserActivity() = Unit
    }

    @Test
    fun validationEnforcesHttpsForPublicAndAllowsLocalOrTailnetHttp() {
        assertNull(NtfyConfig(enabled = false, serverUrl = "http://example.com", topic = "").validationError())
        assertNotNull(NtfyConfig(enabled = true, serverUrl = "http://ntfy.example.com", topic = "alerts").validationError())
        assertNull(NtfyConfig(enabled = true, serverUrl = "https://ntfy.sh", topic = "my_topic-123").validationError())
        assertNull(NtfyConfig(enabled = true, serverUrl = "http://127.0.0.1:8080", topic = "local").validationError())
        assertNull(NtfyConfig(enabled = true, serverUrl = "http://localhost:8080", topic = "local").validationError())
        assertNull(NtfyConfig(enabled = true, serverUrl = "http://100.64.0.42:8080", topic = "tailnet").validationError())
        assertNull(NtfyConfig(enabled = true, serverUrl = "http://ntfy.my-tail.ts.net", topic = "tailnet").validationError())
        assertNotNull(NtfyConfig(enabled = true, serverUrl = "http://100.128.0.1", topic = "badcgnat").validationError())
        assertNotNull(NtfyConfig(enabled = true, serverUrl = "https://ntfy.sh", topic = "bad topic/name").validationError())
    }

    @Test
    fun clientPublishesWithExpectedHeadersAndSanitizesTitle() = runBlocking {
        var capturedUrl = ""
        var capturedHeaders = emptyMap<String, String>()
        var capturedBody = ""
        val client = DesktopNtfyClient(
            configProvider = {
                NtfyConfig(enabled = true, serverUrl = "https://ntfy.sh/", topic = "shellsurge-dev")
            },
            tokenProvider = { "tk_secret" },
            exchange = { url, headers, body ->
                capturedUrl = url
                capturedHeaders = headers
                capturedBody = body
                HttpExchangeResponse(200, "{}")
            },
        )

        val urgentResult = client.send(
            title = "web-01\r\nNeeds approval",
            body = "Allow Bash?",
            isUrgent = true,
        )
        assertTrue(urgentResult.isSuccess)
        assertEquals("https://ntfy.sh/shellsurge-dev", capturedUrl)
        assertEquals("web-01  Needs approval", capturedHeaders["Title"])
        assertEquals("high", capturedHeaders["Priority"])
        assertEquals("warning,computer", capturedHeaders["Tags"])
        assertEquals("Bearer tk_secret", capturedHeaders["Authorization"])
        assertEquals("Allow Bash?", capturedBody)

        val normalResult = client.send(title = "Done", body = "ok", isUrgent = false, isError = false)
        assertTrue(normalResult.isSuccess)
        assertEquals("default", capturedHeaders["Priority"])
        assertEquals("white_check_mark,computer", capturedHeaders["Tags"])
    }

    @Test
    fun tokenStoreSealsUnsealsAndClears() = runBlocking {
        val file = tmp.newFile("ntfy.sealed").apply { delete() }
        val store = NtfyTokenStore(FakeMasterKey(), file)
        assertFalse(store.exists())
        assertNull(store.load())

        store.save("tk_roundtrip")
        assertTrue(store.exists())
        assertEquals("tk_roundtrip", store.load())

        store.clear()
        assertFalse(store.exists())
        assertNull(store.load())
    }
}
