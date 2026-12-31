package tunnel

import (
	"log"
	"net"
	"net/netip"

	"github.com/tailscale/wf"
	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"

	"duo/engine/internal/policy"
)

// guard holds DUO's temporary firewall rules:
//
//   - Plain DNS (port 53) is blocked to every server except the tunnel's own.
//     Windows otherwise asks the DNS servers of all adapters at once, which
//     reveals lookups to the local network even when all other traffic uses
//     the VPN.
//   - IPv6 connections into a tunnel that only carries IPv4 are refused at
//     once. They are already kept off the local network, but without this rule
//     programs would wait for a time-out before trying IPv4.
//
// The rules live in a *dynamic* filtering session: Windows deletes them when
// the session closes or this process ends for any reason, so they can never
// outlive DUO.
type guard struct{ s *wf.Session }

func needsGuard(p policy.Plan) bool { return p.DNSGuard || p.IPv6Reject }

func newGuard(p policy.Plan) (*guard, error) {
	s, err := wf.New(&wf.Options{Name: "DUO", Dynamic: true})
	if err != nil {
		return nil, err
	}
	if p.DNSGuard {
		if err := addDNSRules(s, p.DNS); err != nil {
			s.Close()
			return nil, err
		}
	}
	if p.IPv6Reject {
		// Only affects speed, so failing to add it is no reason not to connect.
		if err := addIPv6Reject(s); err != nil {
			log.Printf("ipv6 rule: %v", err)
		}
	}
	return &guard{s}, nil
}

func (g *guard) Close() {
	if g != nil && g.s != nil {
		g.s.Close()
	}
}

func addIPv6Reject(s *wf.Session) error {
	ifc, err := net.InterfaceByName(Name)
	if err != nil {
		return err
	}
	luid, err := winipcfg.LUIDFromIndex(uint32(ifc.Index))
	if err != nil {
		return err
	}
	sub, err := windows.GenerateGUID()
	if err != nil {
		return err
	}
	id, err := windows.GenerateGUID()
	if err != nil {
		return err
	}
	if err := s.AddSublayer(&wf.Sublayer{ID: wf.SublayerID(sub), Name: "DUO IPv6", Weight: 0xffe0}); err != nil {
		return err
	}
	c := []*wf.Match{{Field: wf.FieldIPLocalInterface, Op: wf.MatchTypeEqual, Value: uint64(luid)}}
	if v6rule == "none" {
		return nil
	}
	if v6rule == "tcp" {
		c = append(c, &wf.Match{Field: wf.FieldIPProtocol, Op: wf.MatchTypeEqual, Value: wf.IPProtoTCP})
	}
	return s.AddRule(&wf.Rule{
		ID: wf.RuleID(id), Name: "DUO: this VPN has no IPv6", Layer: wf.LayerALEAuthConnectV6, Sublayer: wf.SublayerID(sub), Weight: 1,
		Conditions: c, Action: wf.ActionBlock,
	})
}

var v6rule = "tcp"

func addDNSRules(s *wf.Session, allow []netip.Addr) error {
	sub, err := windows.GenerateGUID()
	if err != nil {
		return err
	}
	if err := s.AddSublayer(&wf.Sublayer{ID: wf.SublayerID(sub), Name: "DUO DNS leak protection", Weight: 0xfff0}); err != nil {
		return err
	}
	port53 := func() []*wf.Match {
		return []*wf.Match{
			{Field: wf.FieldIPRemotePort, Op: wf.MatchTypeEqual, Value: uint16(53)},
			{Field: wf.FieldIPProtocol, Op: wf.MatchTypeEqual, Value: wf.IPProtoUDP},
			{Field: wf.FieldIPProtocol, Op: wf.MatchTypeEqual, Value: wf.IPProtoTCP},
		}
	}
	add := func(name string, layer wf.LayerID, weight uint64, action wf.Action, extra ...*wf.Match) error {
		id, err := windows.GenerateGUID()
		if err != nil {
			return err
		}
		return s.AddRule(&wf.Rule{
			ID: wf.RuleID(id), Name: name, Layer: layer, Sublayer: wf.SublayerID(sub),
			Weight: weight, Conditions: append(port53(), extra...), Action: action,
		})
	}
	for _, l := range []struct {
		id wf.LayerID
		v4 bool
	}{{wf.LayerALEAuthConnectV4, true}, {wf.LayerALEAuthConnectV6, false}} {
		if err := add("DUO: allow local DNS", l.id, 100, wf.ActionPermit,
			&wf.Match{Field: wf.FieldFlags, Op: wf.MatchTypeFlagsAllSet, Value: wf.ConditionFlagIsLoopback}); err != nil {
			return err
		}
		for _, a := range allow {
			if a.Is4() != l.v4 {
				continue
			}
			if err := add("DUO: allow VPN DNS", l.id, 100, wf.ActionPermit,
				&wf.Match{Field: wf.FieldIPRemoteAddress, Op: wf.MatchTypeEqual, Value: a}); err != nil {
				return err
			}
		}
		if err := add("DUO: block other DNS", l.id, 1, wf.ActionBlock); err != nil {
			return err
		}
	}
	return nil
}
