// Command shellsurge-tsbridge is the native Linux daemon half of the embedded
// Tailscale bridge (specs/001-linux-desktop-client, T036): it exposes the existing
// tsbridge.Node lifecycle over HTTP on a private Unix domain socket so the Kotlin
// desktop app can drive userspace tsnet networking inside its sandbox with no root,
// no TUN device, and no host tailscaled dependency.
//
// Protocol: contracts/tsbridge-ipc.md §1. The daemon spawns with an open stdin pipe
// owned by the desktop app; stdin EOF (app quit, crash, or SIGKILL) triggers clean
// shutdown within seconds, so no orphan can hold the tsnet state lock.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"runtime/debug"
	"sync"
	"syscall"
	"time"

	tsbridge "io.github.oreillymonitor.shellsurge/tailscalebridge"
)

// nodeStopTimeout bounds node.Stop() on every shutdown path (audit M3).
const nodeStopTimeout = 5 * time.Second

// nodeAPI is the slice of *tsbridge.Node the daemon exposes; an interface so endpoint
// tests can substitute a fake without booting tsnet.
type nodeAPI interface {
	Start(stateDir, hostname, authKey, controlURL string) error
	Stop() error
	Logout() error
	StatusJSON() string
	PeersJSON() string
	PingPeerJSON(target string) string
	ProxyPort() int32
	ProxyUsername() string
	ProxyPassword() string
	StartTCPForward(targetHost string, targetPort int32) (int32, error)
	StopTCPForward(localPort int32) error
	ActiveTCPForwardsJSON() string
}

type server struct {
	node    nodeAPI
	version string
	pid     int
}

type startRequest struct {
	StateDir   string `json:"stateDir"`
	Hostname   string `json:"hostname"`
	AuthKey    string `json:"authKey"`
	ControlURL string `json:"controlUrl"`
}

type pingRequest struct {
	Target string `json:"target"`
}

type forwardStartRequest struct {
	TargetHost string `json:"targetHost"`
	TargetPort int32  `json:"targetPort"`
}

type forwardStopRequest struct {
	LocalPort int32 `json:"localPort"`
}

func (s *server) routes() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health", s.handleHealth)
	mux.HandleFunc("POST /start", s.handleStart)
	mux.HandleFunc("POST /stop", s.handleStop)
	mux.HandleFunc("POST /logout", s.handleLogout)
	mux.HandleFunc("GET /status", s.handleStatus)
	mux.HandleFunc("GET /proxy-auth", s.handleProxyAuth)
	mux.HandleFunc("GET /peers", s.handlePeers)
	mux.HandleFunc("POST /ping", s.handlePing)
	mux.HandleFunc("POST /forwards/start", s.handleForwardStart)
	mux.HandleFunc("POST /forwards/stop", s.handleForwardStop)
	mux.HandleFunc("GET /forwards", s.handleForwards)
	return mux
}

func writeJSON(w http.ResponseWriter, status int, body []byte) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	_, _ = w.Write(body)
}

func writeError(w http.ResponseWriter, status int, err error) {
	body, _ := json.Marshal(map[string]string{"error": err.Error()})
	writeJSON(w, status, body)
}

func decodeBody(r *http.Request, v any) error {
	defer r.Body.Close()
	dec := json.NewDecoder(io.LimitReader(r.Body, 1<<20))
	return dec.Decode(v)
}

func (s *server) handleHealth(w http.ResponseWriter, r *http.Request) {
	body, _ := json.Marshal(map[string]any{
		"ok":      true,
		"pid":     s.pid,
		"version": s.version,
	})
	writeJSON(w, http.StatusOK, body)
}

func (s *server) handleStart(w http.ResponseWriter, r *http.Request) {
	var req startRequest
	if err := decodeBody(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, fmt.Errorf("decode start request: %w", err))
		return
	}
	// A relative stateDir resolves against the daemon's working directory (audit L5);
	// the app always sends an absolute path.
	if req.StateDir != "" && !filepath.IsAbs(req.StateDir) {
		writeError(w, http.StatusBadRequest, errors.New("stateDir must be an absolute path"))
		return
	}
	if err := s.node.Start(req.StateDir, req.Hostname, req.AuthKey, req.ControlURL); err != nil {
		writeError(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, []byte(`{"ok":true}`))
}

func (s *server) handleStop(w http.ResponseWriter, r *http.Request) {
	if err := s.node.Stop(); err != nil {
		writeError(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, []byte(`{"ok":true}`))
}

func (s *server) handleLogout(w http.ResponseWriter, r *http.Request) {
	if err := s.node.Logout(); err != nil {
		writeError(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, []byte(`{"ok":true}`))
}

func (s *server) handleStatus(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, []byte(s.node.StatusJSON()))
}

func (s *server) handleProxyAuth(w http.ResponseWriter, r *http.Request) {
	body, _ := json.Marshal(map[string]any{
		"port":     s.node.ProxyPort(),
		"username": s.node.ProxyUsername(),
		"password": s.node.ProxyPassword(),
	})
	writeJSON(w, http.StatusOK, body)
}

func (s *server) handlePeers(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, []byte(s.node.PeersJSON()))
}

func (s *server) handlePing(w http.ResponseWriter, r *http.Request) {
	var req pingRequest
	if err := decodeBody(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, fmt.Errorf("decode ping request: %w", err))
		return
	}
	if req.Target == "" {
		writeError(w, http.StatusBadRequest, errors.New("target is required"))
		return
	}
	writeJSON(w, http.StatusOK, []byte(s.node.PingPeerJSON(req.Target)))
}

func (s *server) handleForwardStart(w http.ResponseWriter, r *http.Request) {
	var req forwardStartRequest
	if err := decodeBody(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, fmt.Errorf("decode forward request: %w", err))
		return
	}
	localPort, err := s.node.StartTCPForward(req.TargetHost, req.TargetPort)
	if err != nil {
		writeError(w, http.StatusInternalServerError, err)
		return
	}
	body, _ := json.Marshal(map[string]any{"localPort": localPort})
	writeJSON(w, http.StatusOK, body)
}

func (s *server) handleForwardStop(w http.ResponseWriter, r *http.Request) {
	var req forwardStopRequest
	if err := decodeBody(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, fmt.Errorf("decode forward stop request: %w", err))
		return
	}
	if err := s.node.StopTCPForward(req.LocalPort); err != nil {
		writeError(w, http.StatusInternalServerError, err)
		return
	}
	writeJSON(w, http.StatusOK, []byte(`{"ok":true}`))
}

func (s *server) handleForwards(w http.ResponseWriter, r *http.Request) {
	writeJSON(w, http.StatusOK, []byte(s.node.ActiveTCPForwardsJSON()))
}

// listenUnix binds the daemon socket, reclaiming a stale socket file left by a crashed
// predecessor (connect-refused) but refusing to steal a live daemon's socket.
func listenUnix(path string) (net.Listener, error) {
	ln, err := net.Listen("unix", path)
	if err == nil {
		return ln, nil
	}
	// Something occupies the path: if a live daemon answers, fail loudly.
	conn, dialErr := net.DialTimeout("unix", path, 500*time.Millisecond)
	if dialErr == nil {
		_ = conn.Close()
		return nil, fmt.Errorf("socket %s is already served by a live tsbridge", path)
	}
	_ = os.Remove(path)
	return net.Listen("unix", path)
}

// stopNodeBounded stops the node behind a deadline: Start holds the lifecycle mutex
// across tsnet bring-up, so a stalled Start could otherwise wedge shutdown (and the
// serve-error path) on node.Stop forever — tailscale_security_audit.md M3. On timeout
// the stop goroutine is abandoned; process exit reclaims it, exactly like the app-side
// destroyForcibly fallback.
func stopNodeBounded(node nodeAPI, timeout time.Duration) {
	stopped := make(chan struct{})
	go func() {
		_ = node.Stop()
		close(stopped)
	}()
	select {
	case <-stopped:
	case <-time.After(timeout):
	}
}

// run serves until stdin EOF, a signal, or a server error — then stops the node and
// removes the socket file. Returns nil on clean shutdown.
func run(socketPath string, stdin io.Reader, node nodeAPI) error {
	prevUmask := syscall.Umask(0o077)
	defer syscall.Umask(prevUmask)

	ln, err := listenUnix(socketPath)
	if err != nil {
		return fmt.Errorf("listen %s: %w", socketPath, err)
	}
	defer func() {
		_ = ln.Close()
		_ = os.Remove(socketPath)
	}()
	if err := os.Chmod(socketPath, 0o600); err != nil {
		return fmt.Errorf("chmod socket: %w", err)
	}

	srv := &http.Server{
		Handler: (&server{node: node, version: tailscaleVersion(), pid: os.Getpid()}).routes(),
		// Bound header reads so a client that connects and stalls cannot pin a handler
		// goroutine (audit L5); the socket is local, so 5s is generous.
		ReadHeaderTimeout: 5 * time.Second,
	}
	serveErr := make(chan error, 1)
	go func() { serveErr <- srv.Serve(ln) }()

	shutdown := make(chan struct{})
	var once sync.Once
	trigger := func() { once.Do(func() { close(shutdown) }) }

	go func() {
		_, _ = io.Copy(io.Discard, stdin) // blocks until the app closes our stdin
		trigger()
	}()
	sigCh := make(chan os.Signal, 1)
	signal.Notify(sigCh, syscall.SIGTERM, syscall.SIGINT)
	go func() {
		<-sigCh
		trigger()
	}()
	defer signal.Stop(sigCh)

	select {
	case <-shutdown:
		ctx, cancel := context.WithTimeout(context.Background(), 2*time.Second)
		defer cancel()
		_ = srv.Shutdown(ctx)
	case err := <-serveErr:
		if err != nil && !errors.Is(err, http.ErrServerClosed) {
			// The server died on its own: the node must not outlive it, or the tsnet state
			// lock stays held and the next start fails until the socket file is cleaned up.
			stopNodeBounded(node, nodeStopTimeout)
			return fmt.Errorf("serve: %w", err)
		}
	}
	stopNodeBounded(node, nodeStopTimeout)
	<-serveErr
	return nil
}

// tailscaleVersion reports the tailscale.com module version from build info (the
// /health "version" field), falling back to "unknown" for local builds.
func tailscaleVersion() string {
	info, ok := debug.ReadBuildInfo()
	if !ok {
		return "unknown"
	}
	for _, dep := range info.Deps {
		if dep.Path == "tailscale.com" {
			return dep.Version
		}
	}
	return "unknown"
}

func main() {
	socket := flag.String("socket", "", "path to the Unix domain socket to serve on (required)")
	flag.Parse()
	if *socket == "" {
		fmt.Fprintln(os.Stderr, "usage: shellsurge-tsbridge --socket <path>")
		os.Exit(2)
	}
	if err := run(*socket, os.Stdin, tsbridge.NewNode()); err != nil {
		fmt.Fprintln(os.Stderr, "shellsurge-tsbridge:", err)
		os.Exit(1)
	}
}
