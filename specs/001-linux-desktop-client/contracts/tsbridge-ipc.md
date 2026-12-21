# Contract: `shellsurge-tsbridge` & Single-Instance Unix Domain Sockets

**Feature**: `001-linux-desktop-client` | **Date**: 2026-11-30

---

## 1. `shellsurge-tsbridge` Daemon Protocol (`tsbridge.sock`)

Compiled from `tailscale-bridge/cmd/tsbridge` (sharing `bridge.go`, `socks5.go`, `forward.go`, `netif_unix.go`, `netif_other.go`).

### Launch & Process Lifecycle Contract
- **Invocation:** Spawned by `:desktop` (`DesktopTailscaleBackend`) when embedded Tailscale is started:
  ```text
  /app/bin/shellsurge-tsbridge --socket <runtime_dir>/tsbridge.sock
  ```
- **Socket permissions:** Created with `umask 0077` / `chmod 0600` inside `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/`.
- **Orphan prevention (stdin-EOF watch):** `shellsurge-tsbridge` reads `os.Stdin` in a dedicated goroutine. When `:desktop` closes the pipe (normal quit, crash, or `SIGKILL`), `os.Stdin` returns `io.EOF`, triggering `node.Stop()`, closing `tsbridge.sock`, removing the socket file, and exiting `0` within 2 seconds.
- **Signals:** `SIGTERM` / `SIGINT` trigger the same graceful `node.Stop()` and socket cleanup.

### HTTP-over-UDS Endpoints
All requests and responses use `Content-Type: application/json` over the Unix domain socket:

| Method & Path | Request JSON | Response JSON (`200 OK` unless error) | Maps to `tsbridge.Node` |
|---|---|---|---|
| `GET /health` | — | `{"ok":true,"pid":1234,"version":"v1.104.7"}` | Readiness check |
| `POST /start` | `{"stateDir":"...","hostname":"...","authKey":"...","controlUrl":"..."}` | `{"ok":true}` | `Node.Start(...)` |
| `POST /stop` | — | `{"ok":true}` | `Node.Stop()` |
| `POST /logout` | — | `{"ok":true}` | `Node.Logout()` |
| `GET /status` | — | `nodeStatusSnapshot` (`state`, `authUrl`, `selfHostname`, `selfIp`, `tailnetName`, `magicDnsSuffix`, `proxyPort`, `peersVersion`, `lastError`, `detail`) | `Node.StatusJSON()` |
| `GET /proxy-auth` | — | `{"port":12345,"username":"...","password":"..."}` | `ProxyPort/Username/Password` |
| `GET /peers` | — | `[]peerSnapshot` | `Node.PeersJSON()` |
| `POST /ping` | `{"target":"..."}` | `pingResultSnapshot` (`ip`, `nodeName`, `latencyMs`, `direct`, `endpoint`, `derpRegionCode`, `derpRegionId`, `peerRelay`, `error`) | `Node.PingPeerJSON(target)` |
| `POST /forwards/start` | `{"targetHost":"...","targetPort":22}` | `{"localPort":23456}` | `Node.StartTCPForward(...)` |
| `POST /forwards/stop` | `{"localPort":23456}` | `{"ok":true}` | `Node.StopTCPForward(...)` |
| `GET /forwards` | — | `[]tcpForwardSnapshot` | `Node.ActiveTCPForwardsJSON()` |

- **SOCKS5 & TCP Forwards:** Bind strictly to `127.0.0.1:0` (loopback-only) with per-start random hex credentials, matching Android's `socks5.go` and `forward.go`.
- **Errors:** Return `400` / `500` with `{"error":"<message>"}`.

---

## 2. Single-Instance & `ssh://` Forwarding Protocol (`instance.sock`)

- **Socket path:** `$XDG_RUNTIME_DIR/app/io.github.oreillymonitor.shellsurge/instance.sock` (mode `0600`).
- **Startup behavior:**
  1. Primary instance attempts to bind `instance.sock` (if an unowned stale socket exists after a hard crash and `connect()` fails with `ECONNREFUSED`, unlink stale file and bind).
  2. Secondary launch connects to `instance.sock`, sends one JSON line, waits for `{"ok":true}`, and exits `0`:
     ```json
     {"action":"activate","uri":"ssh://user@host:2222"}
     ```
     (`"uri"` is `null` if launched normally without an `ssh://` argument.)
  3. Primary instance raises/focuses its single main window on `Dispatchers.Main` and, if `"uri"` is present and parses cleanly (`ssh://[user@]host[:port]`), opens the matching saved host or pre-fills Quick Connect (never bypassing TOFU host verification).
