package tunnel

import (
	"net"
	"net/netip"
	"unsafe"

	"golang.org/x/sys/windows"
	"golang.zx2c4.com/wireguard/windows/tunnel/winipcfg"
)

var procGetBestRoute2 = windows.NewLazySystemDLL("iphlpapi.dll").NewProc("GetBestRoute2")

// Public addresses used only as routing-table look-ups. No packet is sent.
var (
	lookupV4 = netip.MustParseAddr("1.1.1.1")
	lookupV6 = netip.MustParseAddr("2606:4700:4700::1111")
)

// readRouting asks Windows which adapter Internet traffic would use right now.
func readRouting() *Routing {
	ifc, err := net.InterfaceByName(Name)
	if err != nil {
		return nil
	}
	return &Routing{V4: routeOf(lookupV4, ifc.Index), V6: routeOf(lookupV6, ifc.Index)}
}

func routeOf(dst netip.Addr, tunnelIndex int) string {
	var d, src winipcfg.RawSockaddrInet
	if err := d.SetAddr(dst); err != nil {
		return "none"
	}
	var row winipcfg.MibIPforwardRow2
	r, _, _ := procGetBestRoute2.Call(0, 0, 0,
		uintptr(unsafe.Pointer(&d)), 0,
		uintptr(unsafe.Pointer(&row)), uintptr(unsafe.Pointer(&src)))
	if r != 0 {
		return "none"
	}
	if int(row.InterfaceIndex) == tunnelIndex {
		return "tunnel"
	}
	return "outside"
}
