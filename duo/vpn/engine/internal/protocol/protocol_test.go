package protocol

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestParseRequest(t *testing.T) {
	if r, err := ParseRequest([]byte(`{"id":7,"method":"status"}`)); err != nil || r.ID != 7 {
		t.Fatal(r, err)
	}
	for _, bad := range []string{``, `{`, `[]`, `{"id":1,"method":"exec"}`, `{"id":-1,"method":"status"}`,
		`{"id":1,"method":"status","extra":1}`, `{"id":1,"method":"status"}{"id":2}`} {
		if _, err := ParseRequest([]byte(bad)); err == nil {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestParseUp(t *testing.T) {
	ok := map[string]any{"tag": "a1-b2", "config": "[Interface]", "killSwitch": true, "protectIpv6": true, "dns": []string{"9.9.9.9", "2620:fe::fe"}}
	enc := func(k string, v any) json.RawMessage {
		m := map[string]any{}
		for a, b := range ok {
			m[a] = b
		}
		if k != "" {
			m[k] = v
		}
		b, _ := json.Marshal(m)
		return b
	}
	p, err := ParseUp(enc("", nil))
	if err != nil || len(p.ParsedDNS) != 2 || !p.KillSwitch {
		t.Fatal(p, err)
	}
	bad := map[string]any{
		"tag":    `..\evil`,
		"config": strings.Repeat("x", MaxConfig+1),
		"dns":    []string{"1.1.1.1; calc"},
		"script": "calc.exe",
		"mtu":    1500,
	}
	for k, v := range bad {
		if _, err := ParseUp(enc(k, v)); err == nil {
			t.Errorf("accepted bad %s", k)
		}
	}
	if p, err := ParseUp(enc("mtu", 1360)); err != nil || p.MTU != 1360 {
		t.Error("mtu", p.MTU, err)
	}
	for _, d := range []string{"127.0.0.1", "0.0.0.0", "224.0.0.1", "fe80::1%eth0", "localhost"} {
		if _, err := ParseUp(enc("dns", []string{d})); err == nil {
			t.Errorf("accepted dns %q", d)
		}
	}
}

func TestErrorsNeverEchoInput(t *testing.T) {
	secret := "aPrivateKeyThatMustNotLeak"
	_, err := ParseUp(json.RawMessage(`{"tag":"x","config":"` + secret + `","killSwitch":"` + secret + `"}`))
	if err == nil || strings.Contains(err.Error(), secret) {
		t.Fatalf("leaked or accepted: %v", err)
	}
}
