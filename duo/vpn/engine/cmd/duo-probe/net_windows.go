package main

import (
	"encoding/binary"
	"errors"
	"net/netip"
	"runtime"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

var (
	iphlpapi         = windows.NewLazySystemDLL("iphlpapi.dll")
	icmpCreateFile   = iphlpapi.NewProc("IcmpCreateFile")
	icmp6CreateFile  = iphlpapi.NewProc("Icmp6CreateFile")
	icmpCloseHandle  = iphlpapi.NewProc("IcmpCloseHandle")
	icmpSendEcho     = iphlpapi.NewProc("IcmpSendEcho")
	icmp6SendEcho2   = iphlpapi.NewProc("Icmp6SendEcho2")
	errNoReply       = errors.New("no reply")
	invalidHandle    = ^uintptr(0)
	icmpReplyStatus4 = uintptr(4)  // ICMP_ECHO_REPLY.Status
	icmpReplyStatus6 = uintptr(28) // ICMPV6_ECHO_REPLY.Status, after the packed 26-byte address and padding
)

type ipOption struct {
	TTL, Tos, Flags, OptionsSize uint8
	OptionsData                  uintptr
}

// ping sends one ICMP echo through the Windows ICMP API, which needs no
// administrator rights and no parsing of localised ping.exe output.
func ping(ip netip.Addr, timeout time.Duration) (time.Duration, error) {
	return echo(ip, []byte("DUO latency test"), 0, timeout)
}

const dontFragment = 2 // IP_FLAG_DF

// fits reports whether an IPv4 packet of size bytes reaches ip in one piece.
func fits(ip netip.Addr, size int, timeout time.Duration) bool {
	const headers = 20 + 8 // IPv4 and ICMP
	_, err := echo(ip, make([]byte, size-headers), dontFragment, timeout)
	return err == nil
}

func echo(ip netip.Addr, payload []byte, flags uint8, timeout time.Duration) (time.Duration, error) {
	create := icmpCreateFile
	if ip.Is6() {
		create = icmp6CreateFile
	}
	h, _, err := create.Call()
	if h == invalidHandle {
		return 0, err
	}
	defer icmpCloseHandle.Call(h)

	opt := &ipOption{TTL: 128, Flags: flags}
	reply := make([]byte, 512+len(payload))
	var pin runtime.Pinner
	defer pin.Unpin()
	pin.Pin(&reply[0])
	pin.Pin(&payload[0])
	pin.Pin(opt)

	start := time.Now()
	var n uintptr
	var statusAt uintptr
	if ip.Is4() {
		a := ip.As4()
		n, _, _ = icmpSendEcho.Call(h, uintptr(binary.LittleEndian.Uint32(a[:])),
			uintptr(unsafe.Pointer(&payload[0])), uintptr(len(payload)),
			uintptr(unsafe.Pointer(opt)), uintptr(unsafe.Pointer(&reply[0])), uintptr(len(reply)),
			uintptr(timeout.Milliseconds()))
		statusAt = icmpReplyStatus4
	} else {
		var src, dst winipcfg.RawSockaddrInet
		_ = src.SetAddr(netip.IPv6Unspecified())
		_ = dst.SetAddr(ip)
		n, _, _ = icmp6SendEcho2.Call(h, 0, 0, 0,
			uintptr(unsafe.Pointer(&src)), uintptr(unsafe.Pointer(&dst)),
			uintptr(unsafe.Pointer(&payload[0])), uintptr(len(payload)),
			uintptr(unsafe.Pointer(opt)), uintptr(unsafe.Pointer(&reply[0])), uintptr(len(reply)),
			uintptr(timeout.Milliseconds()))
		statusAt = icmpReplyStatus6
	}
	d := time.Since(start)
	if n == 0 || binary.LittleEndian.Uint32(reply[statusAt:]) != 0 {
		return 0, errNoReply
	}
	return d, nil
}

type adapter struct {
	Name        string   `json:"name"`
	Description string   `json:"description"`
	Up          bool     `json:"up"`
	IPv4        bool     `json:"ipv4"`
	IPv6        bool     `json:"ipv6"`
	DNS         []string `json:"dns,omitempty"`
}

func adapters() result {
	list, err := winipcfg.GetAdaptersAddresses(windows.AF_UNSPEC, winipcfg.GAAFlagIncludeGateways)
	if err != nil {
		return result{Code: "unavailable"}
	}
	out := []adapter{}
	for _, a := range list {
		if a.IfType == winipcfg.IfTypeSoftwareLoopback {
			continue
		}
		x := adapter{Name: a.FriendlyName(), Description: a.Description(), Up: a.OperStatus == winipcfg.IfOperStatusUp}
		for u := a.FirstUnicastAddress; u != nil; u = u.Next {
			ip, ok := netip.AddrFromSlice(u.Address.IP())
			if !ok || ip.IsLinkLocalUnicast() {
				continue
			}
			if ip.Unmap().Is4() {
				x.IPv4 = true
			} else {
				x.IPv6 = true
			}
		}
		for d := a.FirstDNSServerAddress; d != nil; d = d.Next {
			// Windows lists these three as placeholders when none is set.
			if ip := d.Address.IP().String(); ip != "fec0:0:0:ffff::1" && ip != "fec0:0:0:ffff::2" && ip != "fec0:0:0:ffff::3" {
				x.DNS = append(x.DNS, ip)
			}
		}
		out = append(out, x)
	}
	return result{OK: true, Adapters: out}
}
