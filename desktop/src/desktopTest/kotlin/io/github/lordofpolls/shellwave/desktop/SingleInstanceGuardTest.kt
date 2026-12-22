package io.github.lordofpolls.shellwave.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** T026: primary binds instance.sock (0600), secondary notifies it, stale sockets rebind. */
class SingleInstanceGuardTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun primaryBindsWith0600AndSecondaryNotifies() {
        val sock = tmp.root.toPath().resolve("instance.sock")
        val primary = SingleInstanceGuard(sock)
        try {
            assertEquals(
                SingleInstanceGuard.AcquireResult.Primary,
                primary.tryAcquire(null),
            )
            val perms = Files.getPosixFilePermissions(sock)
            assertEquals("rw-------", PosixFilePermissions.toString(perms))

            val latch = CountDownLatch(1)
            var seenUri: String? = "unset"
            primary.startServing { uri ->
                seenUri = uri
                latch.countDown()
            }

            val secondary = SingleInstanceGuard(sock)
            assertEquals(
                SingleInstanceGuard.AcquireResult.SecondaryNotified,
                secondary.tryAcquire("ssh://alice@example.com:2222"),
            )
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            assertEquals("ssh://alice@example.com:2222", seenUri)
        } finally {
            primary.close()
        }
    }

    @Test
    fun staleSocketFileIsRebound() {
        val sock = tmp.root.toPath().resolve("instance.sock")
        Files.createFile(sock) // leftover from a crashed instance; nobody listens
        val guard = SingleInstanceGuard(sock)
        try {
            assertEquals(
                SingleInstanceGuard.AcquireResult.Primary,
                guard.tryAcquire(null),
            )
        } finally {
            guard.close()
        }
    }

    @Test
    fun parseSshUriAcceptsContractForms() {
        assertEquals(
            SingleInstanceGuard.SshUriTarget("example.com", 22, null),
            SingleInstanceGuard.parseSshUri("ssh://example.com"),
        )
        assertEquals(
            SingleInstanceGuard.SshUriTarget("example.com", 2222, "alice"),
            SingleInstanceGuard.parseSshUri("ssh://alice@example.com:2222"),
        )
        assertEquals(
            SingleInstanceGuard.SshUriTarget("2001:db8::1", 2200, "bob"),
            SingleInstanceGuard.parseSshUri("ssh://bob@[2001:db8::1]:2200"),
        )
    }

    @Test
    fun parseSshUriRejectsJunk() {
        assertNull(SingleInstanceGuard.parseSshUri(null))
        assertNull(SingleInstanceGuard.parseSshUri(""))
        assertNull(SingleInstanceGuard.parseSshUri("https://example.com"))
        assertNull(SingleInstanceGuard.parseSshUri("ssh://"))
        assertNull(SingleInstanceGuard.parseSshUri("ssh://host:notaport"))
        assertNull(SingleInstanceGuard.parseSshUri("ssh://host:99999"))
    }

    @Test
    fun activateLineRoundTrips() {
        val line = SingleInstanceGuard.activateLine("ssh://a@b:22")
        assertEquals("ssh://a@b:22", SingleInstanceGuard.parseActivateUri(line))
        assertNull(SingleInstanceGuard.parseActivateUri(SingleInstanceGuard.activateLine(null)))
        assertNull(SingleInstanceGuard.parseActivateUri("not json"))
        assertNull(SingleInstanceGuard.parseActivateUri(null))
    }
}
