package io.github.lordofpolls.shellwave.feature.home

import io.github.lordofpolls.shellwave.core.db.entities.HostEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickConnectTest {

    @Test
    fun parseQuickConnectHandlesCommonFormsAndRejectsInvalid() {
        assertNull(parseQuickConnect(""))
        assertNull(parseQuickConnect("   "))
        assertNull(parseQuickConnect("user@"))
        assertNull(parseQuickConnect(":2222"))

        assertEquals(QuickConnectTarget("root", "example.com", 22), parseQuickConnect("example.com"))
        assertEquals(QuickConnectTarget("alice", "example.com", 22), parseQuickConnect("alice@example.com"))
        assertEquals(QuickConnectTarget("alice", "example.com", 2222), parseQuickConnect("  alice@example.com:2222  "))
        assertEquals(QuickConnectTarget("root", "example.com", 22), parseQuickConnect("@example.com"))
        assertEquals(QuickConnectTarget("bob", "example.com", 22), parseQuickConnect("bob@example.com:notaport"))
    }

    @Test
    fun savedHostsMatchingChecksHostnameCaseInsensitivelyUsernameAndPortExactly() {
        val h1 = HostEntity(1, "Betty", "betty.local", 22, "alice", 1, null, 0)
        val h2 = HostEntity(2, "Betty Alt", "BETTY.LOCAL", 22, "alice", 2, null, 0)
        val h3 = HostEntity(3, "Wrong Case User", "betty.local", 22, "Alice", 3, null, 0)
        val h4 = HostEntity(4, "Wrong Port", "betty.local", 2222, "alice", 4, null, 0)
        val h5 = HostEntity(5, "Label Only", "other.local", 22, "alice", 5, null, 0)

        val matches = savedHostsMatching(
            QuickConnectTarget("alice", "betty.local", 22),
            listOf(h1, h2, h3, h4, h5),
        )
        assertEquals(listOf(1L, 2L), matches.map { it.id })
    }
}
