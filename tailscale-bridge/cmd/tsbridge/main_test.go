package main

import (
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"

	tsbridge "io.github.oreillymonitor.shellsurge/tailscalebridge"
	"time"
)

// T035: endpoint delegation against a fake Node, 0600 socket permissions, and
// stdin-EOF shutdown (orphan prevention) over a real Unix socket.

type fakeNode struct {
	startArgs       [4]string
	startErr        error
	stopCalls       int
	logoutCalls     int
	pingTarget      string
	forwardHost     string
	forwardPort     int32
	forwardErr      error
	stoppedForward  int32
	statusJSON      string
	peersJSON       string
	pingJSON        string
	forwardsJSON    string
	proxyPort       int32
	proxyUser       string
	proxyPass       string
}

func (f *fakeNode) Start(stateDir, hostname, authKey, controlURL string) error {
	f.startArgs = [4]string{stateDir, hostname, authKey, controlURL}
	return f.startErr
}
func (f *fakeNode) Stop() error  { f.stopCalls++; return nil }
func (f *fakeNode) Logout() error { f.logoutCalls++; return nil }
func (f *fakeNode) StatusJSON() string {
	if f.statusJSON != "" {
		return f.statusJSON
	}
	return `{"state":"Running"}`
}
func (f *fakeNode) PeersJSON() string {
	if f.peersJSON != "" {
		return f.peersJSON
	}
	return `[]`
}
func (f *fakeNode) PingPeerJSON(target string) string {
	f.pingTarget = target
	if f.pingJSON != "" {
		return f.pingJSON
	}
	return `{"ip":"100.64.0.1"}`
}
func (f *fakeNode) ProxyPort() int32      { return f.proxyPort }
func (f *fakeNode) ProxyUsername() string { return f.proxyUser }
func (f *fakeNode) ProxyPassword() string { return f.proxyPass }
func (f *fakeNode) StartTCPForward(targetHost string, targetPort int32) (int32, error) {
	f.forwardHost, f.forwardPort = targetHost, targetPort
	return 23456, f.forwardErr
}
func (f *fakeNode) StopTCPForward(localPort int32) error {
	f.stoppedForward = localPort
	return nil
}
func (f *fakeNode) ActiveTCPForwardsJSON() string {
	if f.forwardsJSON != "" {
		return f.forwardsJSON
	}
	return `[]`
}

func doRequest(t *testing.T, srv *server, method, path, body string) *httptest.ResponseRecorder {
	t.Helper()
	var reader io.Reader
	if body != "" {
		reader = strings.NewReader(body)
	}
	req := httptest.NewRequest(method, path, reader)
	rec := httptest.NewRecorder()
	srv.routes().ServeHTTP(rec, req)
	return rec
}

func TestHealthShape(t *testing.T) {
	s := &server{node: &fakeNode{}, version: "v1.104.7", pid: 4242}
	rec := doRequest(t, s, "GET", "/health", "")
	if rec.Code != http.StatusOK {
		t.Fatalf("health status = %d", rec.Code)
	}
	var body map[string]any
	if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil {
		t.Fatal(err)
	}
	if body["ok"] != true || body["version"] != "v1.104.7" || body["pid"] != float64(4242) {
		t.Fatalf("unexpected health body: %v", body)
	}
	if ct := rec.Header().Get("Content-Type"); ct != "application/json" {
		t.Fatalf("content-type = %q", ct)
	}
}

func TestStartDelegatesAndErrors(t *testing.T) {
	fake := &fakeNode{}
	s := &server{node: fake, version: "test", pid: 1}
	rec := doRequest(t, s, "POST", "/start",
		`{"stateDir":"/state","hostname":"host","authKey":"tskey-1","controlUrl":"https://headscale.example"}`)
	if rec.Code != http.StatusOK {
		t.Fatalf("start status = %d body=%s", rec.Code, rec.Body.String())
	}
	if fake.startArgs != [4]string{"/state", "host", "tskey-1", "https://headscale.example"} {
		t.Fatalf("start args = %v", fake.startArgs)
	}

	fake.startErr = errors.New("boom")
	rec = doRequest(t, s, "POST", "/start", `{"stateDir":"/state"}`)
	if rec.Code != http.StatusInternalServerError {
		t.Fatalf("start error status = %d", rec.Code)
	}
	if !strings.Contains(rec.Body.String(), `"error"`) {
		t.Fatalf("expected error envelope, got %s", rec.Body.String())
	}

	rec = doRequest(t, s, "POST", "/start", `not json`)
	if rec.Code != http.StatusBadRequest {
		t.Fatalf("bad json status = %d", rec.Code)
	}
}

func TestStopLogoutStatusProxyAuth(t *testing.T) {
	fake := &fakeNode{
		statusJSON:  `{"state":"Running","proxyPort":12345}`,
		proxyPort:   12345,
		proxyUser:   "user1",
		proxyPass:   "pass1",
	}
	s := &server{node: fake, version: "test", pid: 1}

	if rec := doRequest(t, s, "POST", "/stop", ""); rec.Code != http.StatusOK || fake.stopCalls != 1 {
		t.Fatalf("stop: code=%d calls=%d", rec.Code, fake.stopCalls)
	}
	if rec := doRequest(t, s, "POST", "/logout", ""); rec.Code != http.StatusOK || fake.logoutCalls != 1 {
		t.Fatalf("logout: code=%d calls=%d", rec.Code, fake.logoutCalls)
	}
	rec := doRequest(t, s, "GET", "/status", "")
	if rec.Body.String() != fake.statusJSON {
		t.Fatalf("status passthrough = %s", rec.Body.String())
	}
	rec = doRequest(t, s, "GET", "/proxy-auth", "")
	var auth map[string]any
	if err := json.Unmarshal(rec.Body.Bytes(), &auth); err != nil {
		t.Fatal(err)
	}
	if auth["port"] != float64(12345) || auth["username"] != "user1" || auth["password"] != "pass1" {
		t.Fatalf("proxy-auth = %v", auth)
	}
}

func TestPingPeersAndForwards(t *testing.T) {
	fake := &fakeNode{
		peersJSON:    `[{"hostName":"nas"}]`,
		pingJSON:     `{"ip":"100.64.0.9","latencyMs":3.5}`,
		forwardsJSON: `[{"localPort":23456}]`,
	}
	s := &server{node: fake, version: "test", pid: 1}

	if rec := doRequest(t, s, "GET", "/peers", ""); rec.Body.String() != fake.peersJSON {
		t.Fatalf("peers = %s", rec.Body.String())
	}
	rec := doRequest(t, s, "POST", "/ping", `{"target":"nas"}`)
	if fake.pingTarget != "nas" || rec.Body.String() != fake.pingJSON {
		t.Fatalf("ping target=%q body=%s", fake.pingTarget, rec.Body.String())
	}
	rec = doRequest(t, s, "POST", "/ping", `{}`)
	if rec.Code != http.StatusBadRequest {
		t.Fatalf("empty ping target status = %d", rec.Code)
	}

	rec = doRequest(t, s, "POST", "/forwards/start", `{"targetHost":"nas","targetPort":22}`)
	var started map[string]any
	_ = json.Unmarshal(rec.Body.Bytes(), &started)
	if fake.forwardHost != "nas" || fake.forwardPort != 22 || started["localPort"] != float64(23456) {
		t.Fatalf("forward start host=%q port=%d body=%v", fake.forwardHost, fake.forwardPort, started)
	}
	rec = doRequest(t, s, "POST", "/forwards/stop", `{"localPort":23456}`)
	if rec.Code != http.StatusOK || fake.stoppedForward != 23456 {
		t.Fatalf("forward stop code=%d port=%d", rec.Code, fake.stoppedForward)
	}
	if rec := doRequest(t, s, "GET", "/forwards", ""); rec.Body.String() != fake.forwardsJSON {
		t.Fatalf("forwards = %s", rec.Body.String())
	}
}

func TestUnixSocketPermissionsAndStdinEOFShutdown(t *testing.T) {
	dir := t.TempDir()
	sockPath := filepath.Join(dir, "tsbridge.sock")
	stdinR, stdinW := io.Pipe()
	defer stdinW.Close()

	done := make(chan error, 1)
	go func() { done <- run(sockPath, stdinR, &fakeNode{}) }()

	// Wait for the socket to appear.
	deadline := time.Now().Add(5 * time.Second)
	for {
		if _, err := os.Stat(sockPath); err == nil {
			break
		}
		if time.Now().After(deadline) {
			t.Fatal("socket never appeared")
		}
		time.Sleep(20 * time.Millisecond)
	}

	info, err := os.Stat(sockPath)
	if err != nil {
		t.Fatal(err)
	}
	if perm := info.Mode().Perm(); perm != 0o600 {
		t.Fatalf("socket perm = %o, want 600", perm)
	}

	client := &http.Client{
		Transport: &http.Transport{
			DialContext: func(_ context.Context, _, _ string) (net.Conn, error) {
				return net.Dial("unix", sockPath)
			},
		},
	}
	resp, err := client.Get("http://unix/health")
	if err != nil {
		t.Fatal(err)
	}
	body, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != http.StatusOK || !strings.Contains(string(body), `"ok":true`) {
		t.Fatalf("health over UDS: %d %s", resp.StatusCode, body)
	}

	// Stdin EOF (the app died) must shut the daemon down cleanly and unlink the socket.
	_ = stdinW.Close()
	select {
	case err := <-done:
		if err != nil {
			t.Fatalf("run returned error: %v", err)
		}
	case <-time.After(5 * time.Second):
		t.Fatal("daemon did not exit within 5s of stdin EOF")
	}
	if _, err := os.Stat(sockPath); !os.IsNotExist(err) {
		t.Fatalf("socket file still present after shutdown (err=%v)", err)
	}
}

// TestStartAgainstRealNodeResponds is the deadlock regression: Node.Start used to call the
// public Node.Stop, and once both took the lifecycle mutex the first /start blocked forever -
// no response, no stage file, and SIGTERM could not recover because its Stop wanted the same
// lock. Against the real Node on a real socket, /start must answer. The control URL is a
// closed loopback port, so the node boots hermetically without any network access.
func TestStartAgainstRealNodeResponds(t *testing.T) {
	sock := filepath.Join(t.TempDir(), "ts.sock")
	ln, err := listenUnix(sock)
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	defer func() { _ = ln.Close() }()
	node := tsbridge.NewNode()
	srv := &http.Server{Handler: (&server{node: node, version: "test", pid: os.Getpid()}).routes()}
	done := make(chan error, 1)
	go func() { done <- srv.Serve(ln) }()
	defer func() { _ = node.Stop() }()

	client := &http.Client{
		Transport: &http.Transport{
			DialContext: func(ctx context.Context, _, _ string) (net.Conn, error) {
				var d net.Dialer
				return d.DialContext(ctx, "unix", sock)
			},
		},
		Timeout: 15 * time.Second,
	}

	stateDir := filepath.Join(t.TempDir(), "state")
	body := strings.NewReader(
		`{"stateDir":"` + stateDir + `","hostname":"regression","authKey":"","controlUrl":"https://127.0.0.1:1"}`,
	)
	resp, err := client.Post("http://unix/start", "application/json", body)
	if err != nil {
		t.Fatalf("/start never answered (deadlock regression): %v", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		bodyBytes, _ := io.ReadAll(resp.Body)
		t.Fatalf("/start status %d: %s", resp.StatusCode, string(bodyBytes))
	}

	// And /status must still answer while the node exists - the deadlock also starved it.
	statusResp, err := client.Get("http://unix/status")
	if err != nil {
		t.Fatalf("/status never answered: %v", err)
	}
	defer statusResp.Body.Close()
	var status struct {
		State string `json:"state"`
	}
	if err := json.NewDecoder(statusResp.Body).Decode(&status); err != nil {
		t.Fatalf("decode status: %v", err)
	}
	if status.State == "" {
		t.Fatal("status carried no state")
	}

	// Clean teardown: /stop must answer too, proving Stop is not still queueing on Start's mutex.
	stopResp, err := client.Post("http://unix/stop", "application/json", strings.NewReader(""))
	if err != nil {
		t.Fatalf("/stop never answered: %v", err)
	}
	defer stopResp.Body.Close()
	_ = srv.Close()
	<-done
}

// L5: a relative stateDir resolves against the daemon's working directory and must be
// rejected at the endpoint before the node ever sees it.
func TestStartRejectsRelativeStateDir(t *testing.T) {
	fake := &fakeNode{}
	s := &server{node: fake, version: "test", pid: 1}

	rec := doRequest(t, s, "POST", "/start", `{"stateDir":"relative/state","hostname":"h"}`)
	if rec.Code != http.StatusBadRequest {
		t.Fatalf("relative stateDir status = %d, want 400 (body: %s)", rec.Code, rec.Body.String())
	}
	if fake.startArgs != [4]string{} {
		t.Fatalf("node.Start must not run for a relative stateDir, got %v", fake.startArgs)
	}

	if rec := doRequest(t, s, "POST", "/start", `{"stateDir":"/abs/state"}`); rec.Code != http.StatusOK {
		t.Fatalf("absolute stateDir status = %d, want 200", rec.Code)
	}
}

// blockingNode adapts fakeNode with a Stop that stalls for a fixed duration.
type blockingNode struct {
	fakeNode
	delay   time.Duration
	stopped atomic.Bool
}

func (b *blockingNode) Stop() error {
	time.Sleep(b.delay)
	b.stopped.Store(true)
	return nil
}

// M3: shutdown paths bound node.Stop() behind a deadline so a stalled Start (which holds
// the lifecycle mutex) cannot wedge stdin-EOF/SIGTERM teardown forever.
func TestStopNodeBoundedReturnsWhileStopStalls(t *testing.T) {
	fast := &blockingNode{delay: 10 * time.Millisecond}
	stopNodeBounded(fast, time.Second)
	if !fast.stopped.Load() {
		t.Fatal("a stop that fits the deadline was not completed")
	}

	slow := &blockingNode{delay: 20 * time.Second}
	start := time.Now()
	stopNodeBounded(slow, 50*time.Millisecond)
	if elapsed := time.Since(start); elapsed > 5*time.Second {
		t.Fatalf("stopNodeBounded blocked %v behind a stalled Stop", elapsed)
	}
	if slow.stopped.Load() {
		t.Fatal("the stalled Stop should not have completed within the bound")
	}
}
