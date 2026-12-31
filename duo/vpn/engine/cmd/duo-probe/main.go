// duo-probe runs one network measurement without any privileges and prints a
// single JSON object. The app starts it on demand:
//
//	duo-probe ping <ip> [<ip>...]      first address to answer, with latency
//	duo-probe handshake < request      real WireGuard handshake with a server
//	duo-probe mtu <host> [<ip>]        largest tunnel MTU the way to host allows
//	duo-probe adapters                 network adapters, for diagnostics
//
// The handshake test uses the official wireguard-go implementation with a
// tunnel device that goes nowhere, so testing a server never changes routing.
package main

import (
	"context"
	"encoding/json"
	"io"
	"net/netip"
	"os"
	"time"
)

type result struct {
	OK       bool    `json:"ok"`
	Code     string  `json:"code,omitempty"`
	RTT      float64 `json:"rttMs,omitempty"`
	Target   string  `json:"target,omitempty"`
	MTU      int     `json:"mtu,omitempty"`
	Adapters any     `json:"adapters,omitempty"`
}

func main() {
	var r result
	switch {
	case len(os.Args) >= 3 && os.Args[1] == "ping":
		r = pingFirst(os.Args[2:])
	case len(os.Args) == 2 && os.Args[1] == "handshake":
		var req handshakeRequest
		if err := json.NewDecoder(io.LimitReader(os.Stdin, 16<<10)).Decode(&req); err != nil {
			r = result{Code: "bad_request"}
			break
		}
		ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
		defer cancel()
		r = handshake(ctx, req)
	case (len(os.Args) == 3 || len(os.Args) == 4) && os.Args[1] == "mtu":
		r = pathMTU(os.Args[2:])
	case len(os.Args) == 2 && os.Args[1] == "adapters":
		r = adapters()
	default:
		r = result{Code: "bad_request"}
	}
	_ = json.NewEncoder(os.Stdout).Encode(r)
	if !r.OK {
		os.Exit(1)
	}
}

func pingFirst(args []string) result {
	if len(args) > 6 {
		args = args[:6]
	}
	type answer struct {
		i int
		d time.Duration
	}
	var addrs []netip.Addr
	for _, a := range args {
		if ip, err := netip.ParseAddr(a); err == nil && ip.Zone() == "" {
			addrs = append(addrs, ip.Unmap())
		}
	}
	if len(addrs) == 0 {
		return result{Code: "bad_request"}
	}
	ch := make(chan answer, len(addrs))
	for i, ip := range addrs {
		go func() {
			if d, err := ping(ip, 1500*time.Millisecond); err == nil {
				ch <- answer{i, d}
			} else {
				ch <- answer{-1, 0}
			}
		}()
	}
	// Prefer the earliest address in the list, not merely the fastest one, so
	// repeated measurements refer to the same machine.
	best := answer{-1, 0}
	for range addrs {
		if a := <-ch; a.i >= 0 && (best.i < 0 || a.i < best.i) {
			best = a
		}
	}
	if best.i < 0 {
		return result{Code: "no_reply"}
	}
	return result{OK: true, Target: addrs[best.i].String(), RTT: ms(best.d)}
}

func ms(d time.Duration) float64 { return float64(d.Microseconds()) / 1000 }
