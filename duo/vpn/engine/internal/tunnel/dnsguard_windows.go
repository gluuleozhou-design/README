package tunnel

import (
	"net/netip"

	"github.com/tailscale/wf"
	"golang.org/x/sys/windows"
)

// dnsGuard blocks plain DNS (port 53) to every server except the tunnel's own.
// Windows otherwise asks the DNS servers of all adapters at once, which reveals
// lookups to the local network even when all other traffic uses the VPN.
//
// The rules live in a *dynamic* filtering session: Windows deletes them when
// the session closes or this process ends for any reason, so they can never
// outlive DUO.
type dnsGuard struct{ s *wf.Session }

func newDNSGuard(allow []netip.Addr) (*dnsGuard, error) {
	s, err := wf.New(&wf.Options{Name: "DUO DNS leak protection", Dynamic: true})
	if err != nil {
		return nil, err
	}
	if err := addDNSRules(s, allow); err != nil {
		s.Close()
		return nil, err
	}
	return &dnsGuard{s}, nil
}

func (g *dnsGuard) Close() {
	if g != nil && g.s != nil {
		g.s.Close()
	}
}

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
