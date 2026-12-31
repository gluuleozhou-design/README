package main

import (
	"context"
	"time"
)

// WireGuard adds 60 bytes to a packet when it reaches its server over IPv4.
const overhead = 60

// Tunnel MTUs worth telling apart, best first. 1420 is WireGuard's default and
// fits normal Ethernet. The others fit mobile networks, connections that carry
// IPv4 inside IPv6, and other tunnels.
var mtus = []int{1420, 1412, 1400, 1392, 1380, 1372, 1360, 1340, 1320, 1300, 1280}

const (
	mtuTimeout = 600 * time.Millisecond
	// Once something has answered, larger packets that are still missing get
	// only this much longer: they left at the same moment.
	mtuGrace = 120 * time.Millisecond
)

// pathMTU measures the way to the first host. Many home servers ignore pings;
// the second address then stands in, because the narrow part of the way is
// nearly always this end of it.
func pathMTU(hosts []string) result {
	ctx, cancel := context.WithTimeout(context.Background(), time.Second)
	defer cancel()
	found := make([]chan int, len(hosts))
	for i, host := range hosts {
		found[i] = make(chan int, 1)
		go func() {
			ip, err := resolve(ctx, host)
			if err != nil || !ip.Is4() {
				found[i] <- 0
				return
			}
			found[i] <- largest(func(mtu int) bool { return fits(ip, mtu+overhead, mtuTimeout) }, mtuGrace)
		}()
	}
	for _, c := range found {
		if m := <-c; m != 0 {
			return result{OK: true, MTU: m}
		}
	}
	return result{Code: "no_reply"}
}

// largest tries all sizes at once and returns the largest that works, or 0.
func largest(works func(mtu int) bool, grace time.Duration) int {
	type answer struct {
		i  int
		ok bool
	}
	ch := make(chan answer, len(mtus)+1)
	try := func(i int) { ch <- answer{i, works(mtus[i])} }
	for i := range mtus {
		go try(i)
	}
	go try(0) // twice, so that one lost packet does not cost the best size

	best := len(mtus)
	var late <-chan time.Time
	for range len(mtus) + 1 {
		select {
		case a := <-ch:
			if a.ok && a.i < best {
				best = a.i
				if best == 0 {
					return mtus[0]
				}
				if late == nil {
					late = time.After(grace)
				}
			}
		case <-late:
			return mtus[best]
		}
	}
	if best == len(mtus) {
		return 0
	}
	return mtus[best]
}
