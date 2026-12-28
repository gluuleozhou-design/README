package main

import (
	"bufio"
	"context"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"net"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun"
)

type handshakeRequest struct {
	PrivateKey   string `json:"privateKey"`
	PublicKey    string `json:"publicKey"`
	PresharedKey string `json:"presharedKey"`
	Host         string `json:"host"`
	Port         uint16 `json:"port"`
}

// handshake performs one genuine WireGuard handshake. A WireGuard server stays
// silent towards anyone it does not know, so this is the only test that can
// tell "wrong keys or server down" from "reachable".
func handshake(ctx context.Context, r handshakeRequest) result {
	priv, e1 := hexKey(r.PrivateKey)
	pub, e2 := hexKey(r.PublicKey)
	if e1 != nil || e2 != nil || r.Port == 0 || r.Host == "" {
		return result{Code: "bad_request"}
	}
	ip, err := resolve(ctx, r.Host)
	if err != nil {
		return result{Code: "endpoint_unresolved"}
	}
	ep := netip.AddrPortFrom(ip, r.Port)

	dev := device.NewDevice(newNullTUN(), conn.NewStdNetBind(), device.NewLogger(device.LogLevelSilent, ""))
	defer dev.Close()
	cfg := fmt.Sprintf("private_key=%s\npublic_key=%s\n", priv, pub)
	if r.PresharedKey != "" {
		psk, err := hexKey(r.PresharedKey)
		if err != nil {
			return result{Code: "bad_request"}
		}
		cfg += "preshared_key=" + psk + "\n"
	}
	// The keepalive is what makes the device start a handshake.
	cfg += fmt.Sprintf("endpoint=%s\npersistent_keepalive_interval=25\n", ep)
	if err := dev.IpcSet(cfg); err != nil {
		return result{Code: "bad_request"}
	}
	start := time.Now()
	if err := dev.Up(); err != nil {
		return result{Code: "network_unavailable"}
	}
	for {
		if at, ok := lastHandshake(dev); ok {
			d := at.Sub(start)
			if d <= 0 {
				d = time.Since(start)
			}
			return result{OK: true, Target: ep.String(), RTT: ms(d)}
		}
		select {
		case <-ctx.Done():
			return result{Code: "no_handshake", Target: ep.String()}
		case <-time.After(3 * time.Millisecond):
		}
	}
}

func lastHandshake(dev *device.Device) (time.Time, bool) {
	s, err := dev.IpcGet()
	if err != nil {
		return time.Time{}, false
	}
	var sec, nsec int64
	sc := bufio.NewScanner(strings.NewReader(s))
	for sc.Scan() {
		k, v, _ := strings.Cut(sc.Text(), "=")
		switch k {
		case "last_handshake_time_sec":
			sec, _ = strconv.ParseInt(v, 10, 64)
		case "last_handshake_time_nsec":
			nsec, _ = strconv.ParseInt(v, 10, 64)
		}
	}
	return time.Unix(sec, nsec), sec > 0
}

func resolve(ctx context.Context, host string) (netip.Addr, error) {
	if ip, err := netip.ParseAddr(host); err == nil {
		return ip.Unmap(), nil
	}
	ips, err := net.DefaultResolver.LookupNetIP(ctx, "ip", host)
	if err != nil || len(ips) == 0 {
		return netip.Addr{}, fmt.Errorf("resolve: %w", err)
	}
	for _, ip := range ips {
		if ip.Unmap().Is4() {
			return ip.Unmap(), nil
		}
	}
	return ips[0], nil
}

func hexKey(b64 string) (string, error) {
	b, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(b) != 32 {
		return "", fmt.Errorf("invalid key")
	}
	return hex.EncodeToString(b), nil
}

// nullTUN is a tunnel device that carries no traffic.
type nullTUN struct {
	events chan tun.Event
	closed chan struct{}
}

func newNullTUN() *nullTUN {
	t := &nullTUN{events: make(chan tun.Event, 1), closed: make(chan struct{})}
	t.events <- tun.EventUp
	return t
}

func (t *nullTUN) File() *os.File { return nil }
func (t *nullTUN) Read([][]byte, []int, int) (int, error) {
	<-t.closed
	return 0, os.ErrClosed
}
func (t *nullTUN) Write(b [][]byte, _ int) (int, error) { return len(b), nil }
func (t *nullTUN) MTU() (int, error)                    { return 1420, nil }
func (t *nullTUN) Name() (string, error)                { return "duo-probe", nil }
func (t *nullTUN) Events() <-chan tun.Event             { return t.events }
func (t *nullTUN) BatchSize() int                       { return 1 }
func (t *nullTUN) Close() error {
	close(t.closed)
	close(t.events)
	return nil
}
