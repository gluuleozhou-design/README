// Package protocol defines the newline-delimited JSON spoken between the DUO
// app (unprivileged) and the DUO helper service (LocalSystem). The surface is
// deliberately tiny and every field is validated here before use.
package protocol

import (
	"bytes"
	"encoding/json"
	"fmt"
	"net/netip"
	"regexp"
)

const (
	Version = 1
	// MaxLine bounds a single request. A WireGuard profile is a few KiB.
	MaxLine = 256 << 10
	// MaxConfig bounds the profile text inside an "up" request.
	MaxConfig = 64 << 10
)

// Error is a failure with a stable code the app maps to a readable message.
type Error struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

func (e *Error) Error() string { return e.Code + ": " + e.Message }

func Errorf(code, format string, args ...any) *Error {
	return &Error{Code: code, Message: fmt.Sprintf(format, args...)}
}

// Limits for the tunnel MTU: IPv6 needs 1280, and 1420 is WireGuard's own
// default, which servers and their networks are set up for.
const (
	MinMTU = 1280
	MaxMTU = 1420
)

type Request struct {
	ID     uint32          `json:"id"`
	Method string          `json:"method"`
	Params json.RawMessage `json:"params,omitempty"`
}

type Response struct {
	ID     uint32 `json:"id"`
	Result any    `json:"result,omitempty"`
	Error  *Error `json:"error,omitempty"`
}

type UpParams struct {
	// Tag is the app's opaque profile id, echoed back in status so a restarted
	// app can tell which profile is active.
	Tag         string   `json:"tag"`
	Config      string   `json:"config"`
	KillSwitch  bool     `json:"killSwitch"`
	ProtectIPv6 bool     `json:"protectIpv6"`
	DNS         []string `json:"dns,omitempty"`
	// MTU is the largest packet the network to the server can carry inside
	// the tunnel, as measured by the app. 0 means unknown.
	MTU int `json:"mtu,omitempty"`

	ParsedDNS []netip.Addr `json:"-"`
}

type LogParams struct {
	Lines int `json:"lines"`
}

var (
	tagRE   = regexp.MustCompile(`^[A-Za-z0-9-]{1,64}$`)
	methods = map[string]bool{"hello": true, "up": true, "down": true, "status": true, "poke": true, "log": true}
)

// ParseRequest decodes one line.
func ParseRequest(line []byte) (Request, *Error) {
	var r Request
	if err := strict(line, &r); err != nil {
		return r, Errorf("bad_request", "malformed request")
	}
	if !methods[r.Method] {
		return r, Errorf("bad_request", "unknown method")
	}
	return r, nil
}

// ParseUp decodes and validates the parameters of "up".
func ParseUp(raw json.RawMessage) (UpParams, *Error) {
	var p UpParams
	// Decoder errors can quote their input, which here contains a private
	// key: never pass them on.
	if err := strict(raw, &p); err != nil {
		return p, Errorf("bad_request", "malformed parameters")
	}
	if !tagRE.MatchString(p.Tag) {
		return p, Errorf("bad_request", "invalid tag")
	}
	if len(p.Config) == 0 || len(p.Config) > MaxConfig {
		return p, Errorf("invalid_config", "the configuration is empty or too large")
	}
	if p.MTU != 0 && (p.MTU < MinMTU || p.MTU > MaxMTU) {
		return p, Errorf("bad_request", "invalid MTU")
	}
	if len(p.DNS) > 4 {
		return p, Errorf("bad_request", "too many DNS servers")
	}
	for _, s := range p.DNS {
		a, err := netip.ParseAddr(s)
		if err != nil || a.Zone() != "" || a.IsUnspecified() || a.IsMulticast() || a.IsLoopback() {
			return p, Errorf("bad_request", "invalid DNS server address")
		}
		p.ParsedDNS = append(p.ParsedDNS, a.Unmap())
	}
	return p, nil
}

func ParseLog(raw json.RawMessage) (LogParams, *Error) {
	p := LogParams{Lines: 200}
	if len(raw) > 0 {
		if err := strict(raw, &p); err != nil {
			return p, Errorf("bad_request", "malformed parameters")
		}
	}
	p.Lines = min(max(p.Lines, 1), 1000)
	return p, nil
}

func strict(b []byte, v any) error {
	d := json.NewDecoder(bytes.NewReader(b))
	d.DisallowUnknownFields()
	if err := d.Decode(v); err != nil {
		return err
	}
	if d.More() {
		return fmt.Errorf("trailing data")
	}
	return nil
}
