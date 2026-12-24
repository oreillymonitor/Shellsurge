package io.github.lordofpolls.shellwave.session

import io.github.lordofpolls.shellwave.core.net.BackendTailscalePeer
import io.github.lordofpolls.shellwave.core.net.isTailscaleRoutableHost
import io.github.lordofpolls.shellwave.core.net.parseTailscaleWebTarget
import io.github.lordofpolls.shellwave.core.net.rewriteUrlToLoopback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionInspectorsTest {

    @Test
    fun parseRemoteListeningPortsHandlesSsLsofAndNetstat() {
        val ssOut = """
            __SS__
            LISTEN 0 128 0.0.0.0:22 0.0.0.0:* users:(("sshd",pid=100,fd=3))
            LISTEN 0 128 0.0.0.0:3000 0.0.0.0:*
            LISTEN 0 128 127.0.0.1:3000 0.0.0.0:* users:(("node",pid=4242,fd=12))
            LISTEN 0 128 [::1]:8080 [::]:* users:(("python3",pid=55,fd=4))
        """.trimIndent()
        val ssPorts = parseRemoteListeningPorts(ssOut)
        assertEquals(listOf(3000, 8080), ssPorts.map { it.port })
        assertEquals("node", ssPorts[0].processName)
        assertEquals(4242, ssPorts[0].pid)
        assertEquals("python3", ssPorts[1].processName)

        val lsofOut = """
            __LSOF__
            COMMAND PID USER FD TYPE DEVICE SIZE/OFF NODE NAME
            vite 999 dev 21u IPv4 0x1 0t0 TCP 127.0.0.1:5173 (LISTEN)
        """.trimIndent()
        val lsofPorts = parseRemoteListeningPorts(lsofOut)
        assertEquals(1, lsofPorts.size)
        assertEquals(5173, lsofPorts[0].port)
        assertEquals("vite", lsofPorts[0].processName)

        val netstatOut = """
            __NETSTAT__
            tcp 0 0 127.0.0.1:9000 0.0.0.0:* LISTEN 777/grafana
        """.trimIndent()
        val netstatPorts = parseRemoteListeningPorts(netstatOut)
        assertEquals(1, netstatPorts.size)
        assertEquals(9000, netstatPorts[0].port)
        assertEquals("grafana", netstatPorts[0].processName)
    }

    @Test
    fun parseRemoteTmuxInspectOutputCoversStatesAndTree() {
        assertEquals(RemoteTmuxInspectResult.NotInstalled, parseRemoteTmuxInspectOutput("__NO_TMUX__\n"))
        assertEquals(RemoteTmuxInspectResult.NoServer, parseRemoteTmuxInspectOutput("__NO_SERVER__\n"))

        val output = """
            __SESSIONS__
            bg	0
            shellsurge	1
            __WINDOWS__
            shellsurge	0	claude	1	0	1
            bg	0	logs	1	1	0
            __PANES__
            shellsurge	0	0	dev	node	/home/dev/proj	1
            bg	0	0	tail	tail	/var/log	1
        """.trimIndent()
        val parsed = parseRemoteTmuxInspectOutput(output) as RemoteTmuxInspectResult.Available
        assertEquals("shellsurge", parsed.sessions[0].name) // attached sorted first
        assertTrue(parsed.sessions[0].attached)
        assertEquals(1, parsed.sessions[0].windows.size)
        assertEquals("node", parsed.sessions[0].windows[0].panes[0].currentCommand)
        assertTrue(parsed.sessions[1].windows[0].bellFlag)
    }

    @Test
    fun parseRemoteGitSnapshotAndPromptCwdWork() {
        assertEquals("~/projects/app", extractRemotePromptWorkingDir("user@host:~/projects/app$ "))
        val raw = """
            __SHELLSURGE_GIT_ROOT__
            /home/dev/repo
            __SHELLSURGE_GIT_BRANCH__
            main
            __SHELLSURGE_GIT_STATUS__
             M src/Main.kt
            ?? notes.md
            __SHELLSURGE_GIT_DIFF__
            diff --git a/src/Main.kt b/src/Main.kt
            @@ -1,1 +1,1 @@
            -old
            +new
        """.trimIndent()
        val snap = parseRemoteGitSnapshot(raw)
        assertNull(snap.error)
        assertEquals("/home/dev/repo", snap.repoRoot)
        assertEquals("main", snap.branch)
        assertEquals(2, snap.files.size)
        assertTrue(snap.files[0].diffHunk.contains("+new"))
        assertEquals("(untracked new file)", snap.files[1].diffHunk)

        val gitCmd = buildRemoteGitSnapshotCommand(explicitDir = null, promptDirHint = null, tmuxSessionName = "api")
        assertTrue(gitCmd, gitCmd.contains("-t '\\''=api'\\''"))
        val cwdCmd = buildRemoteResolveWorkingDirCommand(promptDirHint = null, tmuxSessionName = "ui")
        assertTrue(cwdCmd, cwdCmd.contains("-t '\\''=ui'\\''"))
    }

    @Test
    fun remoteTmuxCommandsUseExactTargetsAndScopedSwitchClient() {
        assertEquals("tmux attach -t '=api'", remoteTmuxAttachLine("api"))
        assertEquals("tmux kill-session -t '=api'", remoteTmuxKillSessionCmd("api"))

        val switchCmd = remoteTmuxSwitchClientCmd(sessionName = "ui", currentSessionName = "api")
        assertTrue(switchCmd.contains("tmux list-clients -t '=api'"))
        assertTrue(switchCmd.contains("tmux switch-client -c \"\$CLIENT\" -t '=ui'"))
        assertTrue(switchCmd.contains("= \"1\""))
        assertTrue(switchCmd.contains("exit 42"))
    }

    @Test
    fun tailscaleWebRoutingIdentifiesPeersSubnetsAndRewritesUrls() {
        val peers = listOf(
            BackendTailscalePeer(
                id = "p1",
                hostName = "nas",
                dnsName = "nas.tail-scale.ts.net.",
                ips = listOf("100.64.1.2"),
                os = "linux",
                online = true,
                sshHostKeys = true,
                primaryRoutes = listOf("192.168.50.0/24"),
            ),
        )
        assertTrue(isTailscaleRoutableHost("nas.tail-scale.ts.net", peers, "tail-scale.ts.net"))
        assertTrue(isTailscaleRoutableHost("100.64.5.6", peers))
        assertTrue(isTailscaleRoutableHost("192.168.50.10", peers))
        assertFalse(isTailscaleRoutableHost("example.com", peers))
        assertFalse(isTailscaleRoutableHost("127.0.0.1", peers))

        val target = parseTailscaleWebTarget("http://nas.tail-scale.ts.net:3000/app?x=1#top") {
            isTailscaleRoutableHost(it, peers, "tail-scale.ts.net")
        }
        assertNotNull(target)
        assertEquals("nas.tail-scale.ts.net", target!!.host)
        assertEquals(3000, target.port)
        assertEquals(
            "http://127.0.0.1:45678/app?x=1#top",
            rewriteUrlToLoopback(target.originalUrl, 45678),
        )
    }
}
