package io.github.lordofpolls.shellwave.ssh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T042: background-run refusals moved with ScriptRunner into shared-core. */
class ScriptRunnerRefusalTest {

    private val password = AuthMethod.Password("pw")

    @Test
    fun keyboardInteractiveRefusedBeforeConnecting() {
        val ki = AuthMethod.KeyboardInteractive(
            provider = object : net.schmizz.sshj.userauth.method.ChallengeResponseProvider {
                override fun getSubmethods(): List<String> = emptyList()
                override fun init(resource: net.schmizz.sshj.userauth.password.Resource<*>?, user: String?, hostname: String?) = Unit
                override fun getResponse(prompt: String?, echo: Boolean): CharArray = CharArray(0)
                override fun shouldRetry(): Boolean = false
            }
        )
        val reason = backgroundRefusal("Nightly backup", ki, emptyList())
        assertNotNull(reason)
        assertTrue(reason!!.contains("Nightly backup"))
        assertTrue(reason.contains("needs a prompt"))

        // Also when only a hop is keyboard-interactive.
        val hopReason = backgroundRefusal(
            "Run", password,
            listOf(ProxyHop("jump", 22, "ops", ki)),
        )
        assertNotNull(hopReason)
    }

    @Test
    fun perSignatureApprovalRefused() {
        val gated = AuthMethod.PrivateKey(
            privateKeyPem = "unused",
            passphrase = null,
            signApproval = SignApproval(SignatureGate(1000), "id_ed25519"),
        )
        val reason = backgroundRefusal("Run", gated, emptyList())
        assertNotNull(reason)
        assertTrue(reason!!.contains("fingerprint"))
    }

    @Test
    fun plainPasswordOrKeyPasses() {
        assertNull(backgroundRefusal("Run", password, emptyList()))
        assertNull(
            backgroundRefusal(
                "Run",
                AuthMethod.PrivateKey("unused", null),
                listOf(ProxyHop("jump", 22, "ops", password)),
            )
        )
        assertEquals("pw", (password as AuthMethod.Password).password)
    }
}
