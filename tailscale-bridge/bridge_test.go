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
