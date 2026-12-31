package policy

import (
	"errors"
	"net/netip"
	"slices"
	"testing"
)

func px(s ...string) (out []netip.Prefix) {
	for _, x := range s {
		out = append(out, netip.MustParsePrefix(x))
	}
	return
}
func ad(s ...string) (out []netip.Addr) {
	for _, x := range s {
		out = append(out, netip.MustParseAddr(x))
	}
	return
}
func same(a, b []netip.Prefix) bool {
	a, b = slices.Clone(a), slices.Clone(b)
	c := func(x, y netip.Prefix) int {
		if r := x.Addr().Compare(y.Addr()); r != 0 {
			return r
		}
		return x.Bits() - y.Bits()
	}
	slices.SortFunc(a, c)
	slices.SortFunc(b, c)
	return slices.Equal(a, b)
}

func fullV4() Tunnel {
	return Tunnel{Addresses: px("10.8.0.2/24"), DNS: ad("10.8.0.1"), Peers: [][]netip.Prefix{px("0.0.0.0/0")}}
}

func TestKillSwitchOffUsesHalvesAndGuardsDNS(t *testing.T) {
	p, err := Build(fullV4(), Options{})
	if err != nil {
		t.Fatal(err)
	}
	if !same(p.Peers[0], px("0.0.0.0/1", "128.0.0.0/1")) {
		t.Fatalf("a /0 route would arm the engine's kill switch: %v", p.Peers[0])
	}
	if p.KillSwitch || !p.DNSGuard || !p.FullTunnel || p.IPv6Sinkhole {
		t.Fatalf("unexpected plan %+v", p)
	}
}

func TestKillSwitchOnNormalisesHalvesToDefault(t *testing.T) {
	in := fullV4()
	in.Peers[0] = px("0.0.0.0/1", "128.0.0.0/1", "192.168.5.0/24")
	p, err := Build(in, Options{KillSwitch: true})
	if err != nil {
		t.Fatal(err)
	}
	if !same(p.Peers[0], px("0.0.0.0/0", "192.168.5.0/24")) || !p.KillSwitch || p.DNSGuard {
		t.Fatalf("unexpected plan %+v", p)
	}
}

func TestIPv6SinkholeOnlyForIPv4OnlyFullTunnels(t *testing.T) {
	p, _ := Build(fullV4(), Options{ProtectIPv6: true})
	if !p.IPv6Sinkhole || !same(p.Peers[0], px("0.0.0.0/1", "128.0.0.0/1", "::/1", "8000::/1")) {
		t.Fatalf("IPv6 not contained: %+v", p)
	}
	if !p.Addresses[len(p.Addresses)-1].Addr().Is6() {
		t.Fatal("sinkhole needs an IPv6 source address")
	}

	dual := fullV4()
	dual.Addresses = px("10.8.0.2/24", "fd00::2/64")
	dual.Peers[0] = px("0.0.0.0/0", "::/0")
	p, _ = Build(dual, Options{ProtectIPv6: true, KillSwitch: true})
	if p.IPv6Sinkhole || !p.CarriesIPv6 || len(p.Addresses) != 2 || !same(p.Peers[0], px("0.0.0.0/0", "::/0")) {
		t.Fatalf("dual-stack profile was altered: %+v", p)
	}

	split := Tunnel{Addresses: px("10.8.0.2/24"), Peers: [][]netip.Prefix{px("192.168.1.0/24")}}
	p, err := Build(split, Options{ProtectIPv6: true, KillSwitch: true})
	if err != nil || p.IPv6Sinkhole || p.KillSwitch || p.DNSGuard || p.FullTunnel || !same(p.Peers[0], px("192.168.1.0/24")) {
		t.Fatalf("split tunnel must be left alone: %+v %v", p, err)
	}
}

func TestKillSwitchRefusesWhatItCannotProtect(t *testing.T) {
	in := fullV4()
	in.DNS = nil
	if _, err := Build(in, Options{KillSwitch: true}); !errors.Is(err, ErrDNSRequired) {
		t.Fatalf("want ErrDNSRequired, got %v", err)
	}
	if p, err := Build(in, Options{KillSwitch: true, DNS: ad("9.9.9.9")}); err != nil || p.DNS[0] != ad("9.9.9.9")[0] {
		t.Fatalf("custom DNS should satisfy the kill switch: %v", err)
	}
	in = fullV4()
	in.Peers = append(in.Peers, px("192.168.9.0/24"))
	if _, err := Build(in, Options{KillSwitch: true}); !errors.Is(err, ErrKillSwitchMultiPeer) {
		t.Fatalf("want ErrKillSwitchMultiPeer, got %v", err)
	}
	if _, err := Build(in, Options{}); err != nil {
		t.Fatalf("multi-peer without kill switch is fine: %v", err)
	}
}

func TestTableOffIsRespected(t *testing.T) {
	in := fullV4()
	in.RoutesOff = true
	p, err := Build(in, Options{KillSwitch: true, ProtectIPv6: true})
	if err != nil || p.FullTunnel || p.KillSwitch || !same(p.Peers[0], px("0.0.0.0/0")) {
		t.Fatalf("%+v %v", p, err)
	}
}

func TestBuildDoesNotMutateInput(t *testing.T) {
	in := fullV4()
	_, _ = Build(in, Options{ProtectIPv6: true, DNS: ad("9.9.9.9")})
	if !same(in.Peers[0], px("0.0.0.0/0")) || len(in.Addresses) != 1 || in.DNS[0] != ad("10.8.0.1")[0] {
		t.Fatal("input mutated")
	}
}

func TestProbeTargets(t *testing.T) {
	p, _ := Build(fullV4(), Options{})
	if got := p.ProbeTargets(); !slices.Equal(got, ad("10.8.0.1", "1.1.1.1")) {
		t.Fatalf("%v", got)
	}
	// /32 address, split tunnel: only addresses the tunnel really carries.
	p, _ = Build(Tunnel{Addresses: px("10.8.0.7/32"), Peers: [][]netip.Prefix{px("192.168.1.0/24", "172.16.0.9/32")}}, Options{})
	if got := p.ProbeTargets(); !slices.Equal(got, ad("192.168.1.1", "172.16.0.9")) {
		t.Fatalf("%v", got)
	}
	// Never probe ourselves.
	p, _ = Build(Tunnel{Addresses: px("10.8.0.1/24"), Peers: [][]netip.Prefix{px("10.8.0.0/24")}}, Options{})
	if got := p.ProbeTargets(); len(got) != 0 {
		t.Fatalf("%v", got)
	}
}

func TestIPv6IsRefusedAtOnceOnlyWhenNoneCanWork(t *testing.T) {
	for _, kill := range []bool{false, true} {
		p, err := Build(fullV4(), Options{ProtectIPv6: true, KillSwitch: kill})
		if err != nil || !p.IPv6Sinkhole || !p.IPv6Reject {
			t.Fatalf("kill=%v: %+v %v", kill, p, err)
		}
	}
	private := fullV4()
	private.Peers[0] = px("0.0.0.0/0", "fd12::/64")
	if p, _ := Build(private, Options{ProtectIPv6: true}); !p.IPv6Sinkhole || p.IPv6Reject {
		t.Fatalf("the profile's own IPv6 network must keep working: %+v", p)
	}
	dual := fullV4()
	dual.Peers[0] = px("0.0.0.0/0", "::/0")
	if p, _ := Build(dual, Options{ProtectIPv6: true}); p.IPv6Reject {
		t.Fatalf("this server carries IPv6: %+v", p)
	}
}
