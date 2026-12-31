//go:build !windows

package main

import (
	"errors"
	"net/netip"
	"time"
)

// DUO is a Windows application; these exist so the probe's portable parts can
// be tested on any machine.
func ping(netip.Addr, time.Duration) (time.Duration, error) { return 0, errors.New("unsupported") }

func fits(netip.Addr, int, time.Duration) bool { return false }

func adapters() result { return result{Code: "unavailable"} }
