// Package policy turns a parsed WireGuard profile plus the user's network
// settings into the exact addresses, routes and protections DUO will ask the
// WireGuard engine for. It is pure logic: no Windows APIs, no side effects.
package policy

import (
	"errors"
	"net/netip"
	"slices"
)

var (
	v4Default = netip.MustParsePrefix("0.0.0.0/0")
	v6Default = netip.MustParsePrefix("::/0")
	v4Halves  = [2]netip.Prefix{netip.MustParsePrefix("0.0.0.0/1"), netip.MustParsePrefix("128.0.0.0/1")}
	v6Halves  = [2]netip.Prefix{netip.MustParsePrefix("::/1"), netip.MustParsePrefix("8000::/1")}

	// sinkholeV6 is a private (ULA) address given to the tunnel adapter when
	// the profile has no IPv6 of its own, so Windows has a source address for
	// the IPv6 traffic that is being kept off the physical network.
	sinkholeV6 = netip.MustParsePrefix("fd64:756f:6475::2/128")

	publicV4 = netip.MustParseAddr("1.1.1.1")
)

var (
	// ErrDNSRequired: with the kill switch on and no DNS server inside the
	// tunnel, every name lookup would be blocked.
	ErrDNSRequired = errors.New("kill switch needs a DNS server")
	// ErrKillSwitchMultiPeer: WireGuard for Windows only enforces its kill
	// switch for single-peer full tunnels. DUO refuses rather than connecting
	// without the protection the user asked for.
	ErrKillSwitchMultiPeer = errors.New("kill switch is not available for profiles with several peers")
)

// Options are the user's network settings.
type Options struct {
	KillSwitch bool
	// ProtectIPv6 keeps IPv6 traffic from bypassing an IPv4-only full tunnel.
	ProtectIPv6 bool
	// DNS overrides the profile's DNS servers when non-empty.
	DNS []netip.Addr
}

// Tunnel is the routing-relevant part of a WireGuard profile.
type Tunnel struct {
	Addresses []netip.Prefix
	DNS       []netip.Addr
	// Peers holds each peer's AllowedIPs.
	Peers [][]netip.Prefix
	// RoutesOff mirrors "Table = off": the profile asks for no routes.
	RoutesOff bool
}

// Plan is what will actually be configured.
type Plan struct {
	Addresses []netip.Prefix   `json:"addresses"`
	DNS       []netip.Addr     `json:"dns"`
	Peers     [][]netip.Prefix `json:"peers"`

	FullTunnel   bool `json:"fullTunnel"`
	KillSwitch   bool `json:"killSwitch"`
	DNSGuard     bool `json:"dnsGuard"`
	IPv6Sinkhole bool `json:"ipv6Sinkhole"`
	CarriesIPv6  bool `json:"carriesIpv6"`
	// IPv6Reject: nothing on IPv6 can work through this tunnel, so programs
	// should be told at once instead of waiting for a time-out.
	IPv6Reject bool `json:"ipv6Reject"`
}

// Build computes the plan.
func Build(t Tunnel, o Options) (Plan, error) {
	p := Plan{
		Addresses: slices.Clone(t.Addresses),
		DNS:       slices.Clone(t.DNS),
	}
	if len(o.DNS) > 0 {
		p.DNS = slices.Clone(o.DNS)
	}
	for _, peer := range t.Peers {
		p.Peers = append(p.Peers, slices.Clone(peer))
	}
	if t.RoutesOff {
		return p, nil
	}

	full4, full6 := -1, -1
	for i, peer := range p.Peers {
		if covers(peer, v4Default, v4Halves) {
			full4 = i
		}
		if covers(peer, v6Default, v6Halves) {
			full6 = i
		}
	}
	p.FullTunnel = full4 >= 0
	p.CarriesIPv6 = full6 >= 0
	if full4 < 0 && full6 < 0 {
		// Split tunnel: only the listed networks use the VPN, so "block
		// everything else" would contradict the profile.
		return p, nil
	}

	if p.FullTunnel && full6 < 0 && o.ProtectIPv6 {
		full6 = full4
		p.IPv6Sinkhole = true
		p.IPv6Reject = !slices.ContainsFunc(p.Peers, func(peer []netip.Prefix) bool {
			return slices.ContainsFunc(peer, func(a netip.Prefix) bool { return a.Addr().Is6() })
		})
		if !slices.ContainsFunc(p.Addresses, func(a netip.Prefix) bool { return a.Addr().Is6() }) {
			p.Addresses = append(p.Addresses, sinkholeV6)
		}
	}

	if o.KillSwitch {
		if len(p.Peers) != 1 {
			return Plan{}, ErrKillSwitchMultiPeer
		}
		if len(p.DNS) == 0 {
			return Plan{}, ErrDNSRequired
		}
		p.KillSwitch = true
	}

	// WireGuard for Windows arms its kill switch when it sees a /0 route and
	// leaves it off for the equivalent pair of /1 routes (docs/netquirk.md in
	// wireguard-windows). Rewrite the default routes to match the setting,
	// whichever form the profile used.
	if full4 >= 0 {
		p.Peers[full4] = setDefault(p.Peers[full4], v4Default, v4Halves, p.KillSwitch)
	}
	if full6 >= 0 {
		p.Peers[full6] = setDefault(p.Peers[full6], v6Default, v6Halves, p.KillSwitch)
	}

	// With the kill switch on, WireGuard itself restricts DNS. Otherwise DUO
	// adds its own temporary rule.
	p.DNSGuard = p.FullTunnel && !p.KillSwitch && len(p.DNS) > 0
	return p, nil
}

func covers(allowed []netip.Prefix, def netip.Prefix, halves [2]netip.Prefix) bool {
	has := func(want netip.Prefix) bool {
		return slices.ContainsFunc(allowed, func(a netip.Prefix) bool { return a.Masked() == want })
	}
	return has(def) || (has(halves[0]) && has(halves[1]))
}

func setDefault(allowed []netip.Prefix, def netip.Prefix, halves [2]netip.Prefix, whole bool) []netip.Prefix {
	out := make([]netip.Prefix, 0, len(allowed)+2)
	for _, a := range allowed {
		m := a.Masked()
		if m == def || m == halves[0] || m == halves[1] {
			continue
		}
		out = append(out, a)
	}
	if whole {
		return append(out, def)
	}
	return append(out, halves[0], halves[1])
}

// ProbeTargets lists addresses inside the tunnel that are worth sending a tiny
// packet to, best first. Used to trigger a handshake and to measure latency.
func (p Plan) ProbeTargets() []netip.Addr {
	var out []netip.Addr
	own := func(a netip.Addr) bool {
		return slices.ContainsFunc(p.Addresses, func(x netip.Prefix) bool { return x.Addr() == a })
	}
	routed := func(a netip.Addr) bool {
		for _, peer := range p.Peers {
			for _, n := range peer {
				if n.Contains(a) {
					return true
				}
			}
		}
		return false
	}
	add := func(a netip.Addr) {
		if a.IsValid() && !a.IsUnspecified() && !a.IsMulticast() && !own(a) && routed(a) && !slices.Contains(out, a) {
			out = append(out, a)
		}
	}
	// The server is conventionally the first address of the tunnel's subnet.
	for _, a := range p.Addresses {
		if a.Addr().Is4() {
			bits := a.Bits()
			if bits > 24 {
				bits = 24
			}
			add(netip.PrefixFrom(a.Addr(), bits).Masked().Addr().Next())
		}
	}
	for _, d := range p.DNS {
		add(d)
	}
	for _, peer := range p.Peers {
		for _, n := range peer {
			if n.Bits() == 0 || n.Bits() == 1 {
				continue
			}
			if n.IsSingleIP() {
				add(n.Addr())
			} else {
				add(n.Masked().Addr().Next())
			}
		}
	}
	if p.FullTunnel {
		add(publicV4)
	}
	if len(out) > 4 {
		out = out[:4]
	}
	return out
}
