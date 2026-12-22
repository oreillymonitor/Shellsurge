package tsbridge

import (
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
