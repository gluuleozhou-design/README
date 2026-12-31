// duo-testserver is a real WireGuard server for DUO's tests. It runs entirely
// in user space, answers HTTP and DNS inside the tunnel, and never ships.
//
// It pretends to own a few public addresses. A machine that can fetch
// http://203.0.113.10/ (reserved by RFC 5737, unreachable on the Internet) from
// it is therefore provably sending its Internet traffic through the tunnel.
package main

import (
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"flag"
	"fmt"
	"log"
	"net"
	"net/http"
	"net/netip"
	"os"
	"strconv"
	"strings"
	"sync/atomic"

	"golang.org/x/crypto/curve25519"
	"golang.org/x/net/dns/dnsmessage"
	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"golang.zx2c4.com/wireguard/tun/netstack"
)

func key() (priv, pub [32]byte) {
	_, _ = rand.Read(priv[:])
	p, err := curve25519.X25519(priv[:], curve25519.Basepoint)
	if err != nil {
		log.Fatal(err)
	}
	copy(pub[:], p)
	return
}

func main() {
	port := flag.Int("port", 51820, "UDP port")
	host := flag.String("host", "127.0.0.1", "address clients use to reach this server")
	allowed := flag.String("allowed", "0.0.0.0/0", "AllowedIPs written to the client profile")
	dns := flag.Bool("dns", true, "write a DNS line to the client profile")
	out := flag.String("client-config", "", "write the client's WireGuard profile here")
	state := flag.String("state", "", "keep keys in this file so the server can be restarted")
	token := flag.String("token", "duo", "text returned by the HTTP server inside the tunnel")
	prefix := flag.String("prefix", "10.66.0", "first three parts of the tunnel's private addresses")
	relay := flag.String("relay", "", "PORT=HOST:PORT, forwards UDP arriving inside the tunnel, so that a second tunnel can run through this one")
	flag.Parse()

	var keys [128]byte
	b, err := os.ReadFile(*state)
	if *state == "" || err != nil || copy(keys[:], b) != len(keys) {
		sPriv, sPub := key()
		cPriv, cPub := key()
		copy(keys[0:], sPriv[:])
		copy(keys[32:], sPub[:])
		copy(keys[64:], cPriv[:])
		copy(keys[96:], cPub[:])
		if *state != "" {
			if err := os.WriteFile(*state, keys[:], 0o600); err != nil {
				log.Fatal(err)
			}
		}
	}
	b64 := func(i int) string { return base64.StdEncoding.EncodeToString(keys[i : i+32]) }

	addrs := []netip.Addr{
		netip.MustParseAddr(*prefix + ".1"),
		netip.MustParseAddr("203.0.113.10"),
		netip.MustParseAddr("1.1.1.1"),
	}
	tun, tnet, err := netstack.CreateNetTUN(addrs, nil, 1420)
	if err != nil {
		log.Fatal(err)
	}
	dev := device.NewDevice(tun, conn.NewStdNetBind(), device.NewLogger(device.LogLevelError, "server: "))
	if err := dev.IpcSet(fmt.Sprintf("private_key=%s\nlisten_port=%d\npublic_key=%s\nallowed_ip=%s.2/32\n",
		hex.EncodeToString(keys[0:32]), *port, hex.EncodeToString(keys[96:128]), *prefix)); err != nil {
		log.Fatal(err)
	}
	if err := dev.Up(); err != nil {
		log.Fatal(err)
	}

	if *out != "" {
		var c strings.Builder
		fmt.Fprintf(&c, "[Interface]\nPrivateKey = %s\nAddress = %s.2/24\n", b64(64), *prefix)
		if *dns {
			fmt.Fprintf(&c, "DNS = %s.1\n", *prefix)
		}
		fmt.Fprintf(&c, "\n[Peer]\nPublicKey = %s\nAllowedIPs = %s\nEndpoint = %s\n",
			b64(32), *allowed, net.JoinHostPort(*host, fmt.Sprint(*port)))
		if err := os.WriteFile(*out, []byte(c.String()), 0o600); err != nil {
			log.Fatal(err)
		}
	}

	go serveDNS(tnet)
	if *relay != "" {
		from, to, _ := strings.Cut(*relay, "=")
		if err := serveRelay(tnet, from, to); err != nil {
			log.Fatal(err)
		}
	}
	l, err := tnet.ListenTCP(&net.TCPAddr{Port: 80})
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println("ready")
	log.Fatal(http.Serve(l, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if strings.HasPrefix(r.URL.Path, "/bytes") {
			_, _ = w.Write(make([]byte, 4<<20))
			return
		}
		if r.URL.Path == "/stream" { // until the client hangs up
			for b := make([]byte, 256<<10); ; {
				if _, err := w.Write(b); err != nil {
					return
				}
			}
		}
		fmt.Fprintf(w, "%s %s", *token, r.RemoteAddr)
	})))
}

// serveRelay forwards datagrams between one client in the tunnel and a server
// on this machine.
func serveRelay(tnet *netstack.Net, from, to string) error {
	port, err := strconv.Atoi(from)
	if err != nil {
		return err
	}
	in, err := tnet.ListenUDP(&net.UDPAddr{Port: port})
	if err != nil {
		return err
	}
	out, err := net.Dial("udp", to)
	if err != nil {
		return err
	}
	var client atomic.Value
	go func() {
		b := make([]byte, 65536)
		for {
			n, a, err := in.ReadFrom(b)
			if err != nil {
				return
			}
			client.Store(a)
			_, _ = out.Write(b[:n])
		}
	}()
	go func() {
		b := make([]byte, 65536)
		for {
			n, err := out.Read(b)
			if errors.Is(err, net.ErrClosed) {
				return
			}
			if a, ok := client.Load().(net.Addr); ok && err == nil {
				_, _ = in.WriteTo(b[:n], a)
			}
		}
	}()
	return nil
}

// serveDNS answers every A query with 203.0.113.10. Names starting with "dual"
// also have an IPv6 address, like most large websites. This server carries
// IPv4 only, like many VPN servers, so that address never answers.
func serveDNS(tnet *netstack.Net) {
	pc, err := tnet.ListenUDP(&net.UDPAddr{Port: 53})
	if err != nil {
		log.Fatal(err)
	}
	buf := make([]byte, 1500)
	for {
		n, from, err := pc.ReadFrom(buf)
		if err != nil {
			return
		}
		var m dnsmessage.Message
		if m.Unpack(buf[:n]) != nil || len(m.Questions) != 1 {
			continue
		}
		m.Response, m.Authoritative, m.RecursionAvailable = true, true, true
		m.Additionals = nil
		if q := m.Questions[0]; q.Type == dnsmessage.TypeA {
			m.Answers = []dnsmessage.Resource{{
				Header: dnsmessage.ResourceHeader{Name: q.Name, Type: q.Type, Class: q.Class, TTL: 1},
				Body:   &dnsmessage.AResource{A: [4]byte{203, 0, 113, 10}},
			}}
		}
		if q := m.Questions[0]; q.Type == dnsmessage.TypeAAAA && strings.HasPrefix(q.Name.String(), "dual") {
			m.Answers = []dnsmessage.Resource{{
				Header: dnsmessage.ResourceHeader{Name: q.Name, Type: q.Type, Class: q.Class, TTL: 1},
				Body:   &dnsmessage.AAAAResource{AAAA: netip.MustParseAddr("2606:4700:4700::1111").As16()},
			}}
		}
		if b, err := m.Pack(); err == nil {
			_, _ = pc.WriteTo(b, from)
		}
	}
}
