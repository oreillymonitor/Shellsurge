package tsbridge

import (
	"encoding/json"
	"testing"

	"tailscale.com/ipn"
)

func TestWatchIPNBusMaskValid(t *testing.T) {
	if err := ipn.ValidateNotifyWatchOpt(watchIPNBusMask); err != nil {
		t.Fatalf("watchIPNBusMask invalid: %v", err)
	}
}

// H2: only blank or https:// control URLs are allowed — tsnet passes a custom URL through
// verbatim, and http:// would carry the auth key and node registration in cleartext.
func TestValidateControlURL(t *testing.T) {
	cases := []struct {
		name string
		raw  string
		ok   bool
	}{
		{"blank selects the default control plane", "", true},
		{"whitespace-only is blank", "   ", true},
		{"https host", "https://headscale.example", true},
		{"https host with path", "https://cp.example/api", true},
		{"surrounding whitespace is trimmed", "  https://cp.example  ", true},
		{"plaintext http is rejected", "http://cp.example", false},
		{"no scheme is rejected", "cp.example", false},
		{"no host is rejected", "https://", false},
		{"unparseable is rejected", "::not a url::", false},
	}
	for _, tc := range cases {
		if err := validateControlURL(tc.raw); (err == nil) != tc.ok {
			t.Fatalf("%s: validateControlURL(%q) err = %v, want ok=%v", tc.name, tc.raw, err, tc.ok)
		}
	}
}

// H2: Start must refuse an http:// control URL before touching any state, so no key ever
// leaves the machine toward a plaintext or rogue control plane.
func TestStartRejectsPlaintextControlURL(t *testing.T) {
	n := NewNode()
	if err := n.Start(t.TempDir(), "host", "tskey-x", "http://cp.example"); err == nil {
		t.Fatal("Start with an http:// control URL must fail")
	}
}

// Start/Stop/Restart cycle on a single stateDir must release the tsnet state lock cleanly,
// stop idempotently, and never deadlock.
func TestStartStopRestartCycleNoDeadlockOrLeak(t *testing.T) {
	// Node.Start calls configureSandboxEnv, which mutates TMPDIR and XDG env vars.
	// Register them with t.Setenv so Go restores them before later tests call t.TempDir().
	for _, key := range []string{"TS_LOGS_DIR", "TMPDIR", "XDG_CACHE_HOME", "XDG_CONFIG_HOME"} {
		t.Setenv(key, "")
	}
	stateDir := t.TempDir()
	n := NewNode()
	defer func() { _ = n.Stop() }()

	if err := n.Start(stateDir, "cycle-test", "", "https://127.0.0.1:1"); err != nil {
		t.Fatalf("first Start failed: %v", err)
	}
	if port := n.ProxyPort(); port <= 0 {
		t.Fatalf("expected active SOCKS5 proxy port after Start, got %d", port)
	}

	if err := n.Stop(); err != nil {
		t.Fatalf("first Stop failed: %v", err)
	}
	// Second Stop must be idempotent.
	if err := n.Stop(); err != nil {
		t.Fatalf("second Stop failed: %v", err)
	}
	if port := n.ProxyPort(); port != 0 {
		t.Fatalf("expected proxy port 0 after Stop, got %d", port)
	}
	var st nodeStatusSnapshot
	if err := json.Unmarshal([]byte(n.StatusJSON()), &st); err != nil {
		t.Fatalf("decode status: %v", err)
	}
	if st.State != "Stopped" {
		t.Fatalf("expected Stopped state, got %q", st.State)
	}

	// Restarting on the same stateDir proves the previous tsnet server released the lock.
	if err := n.Start(stateDir, "cycle-test", "", "https://127.0.0.1:1"); err != nil {
		t.Fatalf("second Start failed (state lock leak?): %v", err)
	}
	if port := n.ProxyPort(); port <= 0 {
		t.Fatalf("expected active SOCKS5 proxy port after restart, got %d", port)
	}
	if err := n.Stop(); err != nil {
		t.Fatalf("final Stop failed: %v", err)
	}
}
