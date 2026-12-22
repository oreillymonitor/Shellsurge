package io.github.lordofpolls.shellwave.ssh

import io.github.lordofpolls.shellwave.core.db.entities.PortForwardEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.BindException

/** T042: extracted forward state machine — dispatch, defaults, failure mapping. */
class PortForwardManagerTest {

    private class FakeSession {
        val localCalls = mutableListOf<List<Any>>()
        val remoteCalls = mutableListOf<List<Any>>()
        val dynamicCalls = mutableListOf<List<Any>>()
        val stopCalls = mutableListOf<Long>()
        var failNextWith: Throwable? = null

        fun manager(onUpdated: (Map<Long, TunnelStatus>) -> Unit = {}): PortForwardManager =
            PortForwardManager(
                startLocal = { id, bind, port, host, tp ->
                    localCalls += listOf(id, bind, port, host, tp)
                    failNextWith?.let { Result.failure<Unit>(it) } ?: Result.success(Unit)
                },
                startRemote = { id, bind, port, host, tp ->
                    remoteCalls += listOf(id, bind, port, host, tp)
                    failNextWith?.let { Result.failure<Unit>(it) } ?: Result.success(Unit)
                },
                startDynamic = { id, bind, port ->
                    dynamicCalls += listOf(id, bind, port)
                    failNextWith?.let { Result.failure<Unit>(it) } ?: Result.success(Unit)
                },
                stopForwardCallback = { stopCalls += it },
                onUpdated = onUpdated,
            )
    }

    private fun forward(
        id: Long = 7L,
        type: String = "LOCAL",
        bindAddress: String? = null,
        bindPort: Int = 8080,
        targetHost: String? = "db.internal",
        targetPort: Int? = 5432,
    ) = PortForwardEntity(
        id = id,
        hostId = 1L,
        type = type,
        bindAddress = bindAddress,
        bindPort = bindPort,
        targetHost = targetHost,
        targetPort = targetPort,
        autoStart = false,
    )

    @Test
    fun localStartDefaultsLoopbackAndMarksRunning() = runBlocking {
        val fake = FakeSession()
        var published: Map<Long, TunnelStatus>? = null
        val manager = fake.manager { published = it }

        manager.start(forward())

        assertEquals(listOf(7L, LOOPBACK_ADDRESS, 8080, "db.internal", 5432), fake.localCalls.single())
        assertEquals(TunnelStatus(7L, TunnelState.RUNNING), manager.tunnels[7L])
        assertEquals(manager.tunnels, published)
    }

    @Test
    fun dynamicStartNeedsNoTarget() = runBlocking {
        val fake = FakeSession()
        val manager = fake.manager()
        manager.start(forward(type = "DYNAMIC", targetHost = null, targetPort = null))
        assertEquals(listOf(7L, LOOPBACK_ADDRESS, 8080), fake.dynamicCalls.single())
        assertEquals(TunnelState.RUNNING, manager.tunnels[7L]!!.state)
    }

    @Test
    fun missingTargetAndUnknownTypeFailVisibly() = runBlocking {
        val fake = FakeSession()
        val manager = fake.manager()

        manager.start(forward(targetHost = null))
        assertEquals(TunnelState.FAILED, manager.tunnels[7L]!!.state)
        assertEquals(
            "Local forward is missing a target host/port",
            manager.tunnels[7L]!!.error,
        )
        assertTrue(fake.localCalls.isEmpty())

        manager.start(forward(id = 8L, type = "BOGUS"))
        assertEquals("Unrecognised forward type: BOGUS", manager.tunnels[8L]!!.error)
    }

    @Test
    fun bindFailureMapsToPortInUse() = runBlocking {
        val fake = FakeSession().apply { failNextWith = BindException("Address already in use") }
        val manager = fake.manager()
        manager.start(forward())
        assertEquals(TunnelState.FAILED, manager.tunnels[7L]!!.state)
        assertEquals("Port already in use", manager.tunnels[7L]!!.error)
    }

    @Test
    fun stopInvokesCallbackAndMarksStopped() = runBlocking {
        val fake = FakeSession()
        val manager = fake.manager()
        manager.start(forward())
        manager.stop(7L)
        assertEquals(listOf(7L), fake.stopCalls)
        assertEquals(TunnelState.STOPPED, manager.tunnels[7L]!!.state)
        assertNull(manager.tunnels[7L]!!.error)
    }

    @Test
    fun sessionReportedStopAndClear() = runBlocking {
        val fake = FakeSession()
        val manager = fake.manager()
        manager.start(forward())
        manager.handleStopped(7L, error = "ssh died")
        assertEquals(TunnelState.FAILED, manager.tunnels[7L]!!.state)
        assertEquals("ssh died", manager.tunnels[7L]!!.error)

        manager.clear()
        assertTrue(manager.tunnels.isEmpty())
    }
}
