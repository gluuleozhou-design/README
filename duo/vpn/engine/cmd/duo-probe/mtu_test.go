package main

import (
	"testing"
	"time"
)

func TestLargest(t *testing.T) {
	path := func(limit int) func(int) bool { return func(mtu int) bool { return mtu <= limit } }
	for limit, want := range map[int]int{1440: 1420, 1420: 1420, 1400: 1400, 1399: 1392, 1361: 1360, 1280: 1280, 1200: 0} {
		if got := largest(path(limit), time.Second); got != want {
			t.Errorf("a path for %d gave %d, want %d", limit, got, want)
		}
	}
}

func TestLargestDoesNotWaitForLostPackets(t *testing.T) {
	start := time.Now()
	got := largest(func(mtu int) bool {
		if mtu > 1360 {
			time.Sleep(2 * time.Second)
			return false
		}
		time.Sleep(20 * time.Millisecond)
		return true
	}, 50*time.Millisecond)
	if d := time.Since(start); got != 1360 || d > time.Second {
		t.Fatalf("got %d after %v", got, d)
	}
}
