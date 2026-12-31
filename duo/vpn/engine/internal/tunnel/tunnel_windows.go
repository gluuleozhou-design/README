// Package tunnel drives the official WireGuard for Windows engine: it installs
// and removes the tunnel service, reads its state from the driver, and adds the
// protections described by a policy.Plan. It must run as LocalSystem.
package tunnel

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log"
	"net"
	"net/netip"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/svc"
	"golang.org/x/sys/windows/svc/mgr"
	"golang.zx2c4.com/wireguard/wgctrl"
	"golang.zx2c4.com/wireguard/windows/conf"
	"golang.zx2c4.com/wireguard/windows/conf/dpapi"

	"duo/engine/internal/policy"
	"duo/engine/internal/protocol"
)

const (
	// Name is the adapter name and the suffix of the tunnel service.
	Name        = "DUO"
	serviceName = "WireGuardTunnel$" + Name

	startTimeout = 40 * time.Second
	stopTimeout  = 40 * time.Second

	// Only LocalSystem and Administrators may look inside the data directory.
	dataDirSDDL = "O:SYG:SYD:PAI(A;OICI;FA;;;SY)(A;OICI;FA;;;BA)"
)

var metricFix = "on"

type State string

const (
	Stopped  State = "stopped"
	Starting State = "starting"
	Running  State = "running"
	Stopping State = "stopping"
	// Failed: the tunnel service ended without being asked to.
	Failed State = "failed"
)

// session is what survives a helper restart. It never contains key material.
type session struct {
	Tag       string      `json:"tag"`
	Plan      policy.Plan `json:"plan"`
	StartedAt time.Time   `json:"startedAt"`
}

type Peer struct {
	Endpoint      string `json:"endpoint"`
	LastHandshake int64  `json:"lastHandshake"` // unix ms, 0 = never
	Rx            int64  `json:"rx"`
	Tx            int64  `json:"tx"`
}

type Routing struct {
	// "tunnel", "outside" or "none" (no route at all).
	V4 string `json:"v4"`
	V6 string `json:"v6"`
}

type Status struct {
	State         State           `json:"state"`
	Tag           string          `json:"tag,omitempty"`
	StartedAt     int64           `json:"startedAt,omitempty"`
	LastHandshake int64           `json:"lastHandshake"`
	Rx            int64           `json:"rx"`
	Tx            int64           `json:"tx"`
	Peers         []Peer          `json:"peers,omitempty"`
	Plan          *policy.Plan    `json:"plan,omitempty"`
	ProbeTargets  []netip.Addr    `json:"probeTargets,omitempty"`
	Routing       *Routing        `json:"routing,omitempty"`
	Error         *protocol.Error `json:"error,omitempty"`
	Now           int64           `json:"now"`
}

// Engine is safe for concurrent use.
type Engine struct {
	exe     string
	dataDir string

	op sync.Mutex // serialises Up and Down

	mu     sync.Mutex
	state  State
	sess   *session
	err    *protocol.Error
	guard  *guard
	cancel context.CancelFunc // aborts an Up in progress

	wgMu sync.Mutex
	wg   *wgctrl.Client
}

// New creates an engine using the wireguard.exe next to the helper.
func New(dir string) *Engine {
	return &Engine{
		exe:     filepath.Join(dir, "wireguard.exe"),
		dataDir: filepath.Join(dir, "data"),
		state:   Stopped,
	}
}

func (e *Engine) configPath() string  { return filepath.Join(e.dataDir, Name+".conf.dpapi") }
func (e *Engine) sessionPath() string { return filepath.Join(e.dataDir, "session.json") }

// PrepareDataDir creates the private directory. Its parent lives under Program
// Files, which ordinary users cannot write to.
func (e *Engine) PrepareDataDir() error {
	sd, err := windows.SecurityDescriptorFromString(dataDirSDDL)
	if err != nil {
		return err
	}
	if err := os.Mkdir(e.dataDir, 0o700); err != nil && !os.IsExist(err) {
		return err
	}
	dacl, _, err := sd.DACL()
	if err != nil {
		return err
	}
	return windows.SetNamedSecurityInfo(e.dataDir, windows.SE_FILE_OBJECT,
		windows.DACL_SECURITY_INFORMATION|windows.PROTECTED_DACL_SECURITY_INFORMATION, nil, nil, dacl, nil)
}

func (e *Engine) setState(s State, err *protocol.Error) {
	e.mu.Lock()
	e.state, e.err = s, err
	e.mu.Unlock()
}

// Up replaces any running tunnel with the given profile and returns once the
// engine reports the adapter is configured. It does NOT mean the server
// answered: callers must look for a handshake in Status.
func (e *Engine) Up(ctx context.Context, p protocol.UpParams) *protocol.Error {
	cfg, plan, perr := buildConfig(p)
	if perr != nil {
		return perr
	}

	e.op.Lock()
	defer e.op.Unlock()

	if err := e.teardown(); err != nil {
		return err
	}
	ctx, cancel := context.WithTimeout(ctx, startTimeout)
	defer cancel()
	e.mu.Lock()
	e.cancel = cancel
	e.state, e.err = Starting, nil
	e.sess = &session{Tag: p.Tag, Plan: plan, StartedAt: time.Now()}
	e.mu.Unlock()

	fail := func(perr *protocol.Error) *protocol.Error {
		if errors.Is(ctx.Err(), context.Canceled) {
			perr = protocol.Errorf("cancelled", "the connection attempt was cancelled")
		}
		log.Printf("up failed: %v", perr)
		if terr := e.teardown(); terr != nil {
			log.Printf("cleanup after failed start: %v", terr)
		}
		return perr
	}

	if err := e.writeConfig(cfg); err != nil {
		log.Printf("write config: %v", err)
		return fail(protocol.Errorf("engine_failed", "could not store the tunnel configuration"))
	}
	e.saveSession()
	log.Printf("starting tunnel (full=%v killSwitch=%v dnsGuard=%v ipv6Sinkhole=%v mtu=%d)",
		plan.FullTunnel, plan.KillSwitch, plan.DNSGuard, plan.IPv6Sinkhole, cfg.Interface.MTU)

	if _, err := e.run(ctx, "/installtunnelservice", e.configPath()); err != nil {
		return fail(protocol.Errorf("engine_failed", "WireGuard could not install the tunnel service: %v", err))
	}
	// wireguard.exe registers the service as automatic. DUO must never come
	// back by itself after a reboot, least of all with a kill switch armed.
	if err := setManualStart(); err != nil {
		return fail(protocol.Errorf("engine_failed", "could not configure the tunnel service: %v", err))
	}
	if perr := waitRunning(ctx); perr != nil {
		return fail(perr)
	}
	if plan.FullTunnel && metricFix == "on" {
		if err := preferAdapter(); err != nil {
			log.Printf("adapter priority: %v", err)
		}
	}
	if needsGuard(plan) {
		g, err := newGuard(plan)
		if err != nil {
			log.Printf("guard: %v", err)
			return fail(protocol.Errorf("firewall_failed", "could not enable DNS leak protection"))
		}
		e.mu.Lock()
		e.guard = g
		e.mu.Unlock()
	}

	e.mu.Lock()
	e.state, e.cancel = Running, nil
	e.sess.StartedAt = time.Now()
	e.mu.Unlock()
	e.saveSession()
	_ = e.Poke()
	return nil
}

// Down removes the tunnel, aborting a start in progress. It is idempotent.
func (e *Engine) Down() *protocol.Error {
	e.mu.Lock()
	if e.cancel != nil {
		e.cancel()
	}
	e.mu.Unlock()
	e.op.Lock()
	defer e.op.Unlock()
	return e.teardown()
}

// teardown must be called with op held.
func (e *Engine) teardown() *protocol.Error {
	exists, err := serviceExists()
	if err != nil {
		return protocol.Errorf("engine_failed", "could not query the tunnel service: %v", err)
	}
	if exists {
		e.setState(Stopping, nil)
		log.Print("stopping tunnel")
		ctx, cancel := context.WithTimeout(context.Background(), stopTimeout)
		defer cancel()
		if err := stopService(ctx); err != nil {
			log.Printf("stop: %v", err)
		}
		if _, err := e.run(ctx, "/uninstalltunnelservice", Name); err != nil {
			log.Printf("uninstall: %v", err)
		}
		if err := waitGone(ctx); err != nil {
			perr := protocol.Errorf("stop_failed", "the WireGuard tunnel service did not stop: %v", err)
			e.setState(Running, perr)
			return perr
		}
	}
	e.mu.Lock()
	if e.guard != nil {
		e.guard.Close()
		e.guard = nil
	}
	e.state, e.err, e.sess, e.cancel = Stopped, nil, nil, nil
	e.mu.Unlock()
	for _, f := range []string{e.configPath(), e.sessionPath()} {
		if err := os.Remove(f); err != nil && !os.IsNotExist(err) {
			log.Printf("remove %s: %v", filepath.Base(f), err)
		}
	}
	return nil
}

// Adopt picks up a tunnel left behind by a previous helper process, or clears
// away its remains. It reports whether a tunnel is running.
func (e *Engine) Adopt() bool {
	e.op.Lock()
	defer e.op.Unlock()
	exists, err := serviceExists()
	if err != nil {
		log.Printf("adopt: %v", err)
		return false
	}
	var s session
	b, rerr := os.ReadFile(e.sessionPath())
	if exists && rerr == nil && json.Unmarshal(b, &s) == nil {
		if st, err := queryService(); err == nil && st.State == svc.Running {
			e.mu.Lock()
			e.sess, e.state = &s, Running
			e.mu.Unlock()
			if needsGuard(s.Plan) {
				g, err := newGuard(s.Plan)
				if err != nil {
					log.Printf("guard: %v", err)
				}
				e.mu.Lock()
				e.guard = g
				e.mu.Unlock()
			}
			log.Print("adopted running tunnel")
			return true
		}
	}
	if perr := e.teardown(); perr != nil {
		log.Printf("adopt cleanup: %v", perr)
	}
	return false
}

// KillSwitchActive reports whether traffic outside the tunnel is being blocked.
func (e *Engine) KillSwitchActive() bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.state == Running && e.sess != nil && e.sess.Plan.KillSwitch
}

// Active reports whether there is anything to tear down.
func (e *Engine) Active() bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.state != Stopped
}

// Status reads the live state from the service manager, the WireGuard driver
// and the routing table. Nothing in it is inferred from what was requested.
func (e *Engine) Status() Status {
	e.mu.Lock()
	st := Status{State: e.state, Error: e.err, Now: time.Now().UnixMilli()}
	var plan *policy.Plan
	if e.sess != nil {
		p := e.sess.Plan
		plan = &p
		st.Tag, st.StartedAt = e.sess.Tag, e.sess.StartedAt.UnixMilli()
	}
	e.mu.Unlock()
	st.Plan = plan
	if st.State != Running {
		return st
	}

	q, err := queryService()
	if err != nil || q.State == svc.Stopped {
		perr := protocol.Errorf("engine_stopped", "the WireGuard tunnel service stopped unexpectedly")
		if err == nil {
			if m := exitError(q); m != nil {
				perr = m
			}
		}
		log.Printf("tunnel lost: %v", perr)
		e.mu.Lock()
		if e.state == Running {
			e.state, e.err = Failed, perr
			if e.guard != nil {
				e.guard.Close()
				e.guard = nil
			}
		}
		st.State, st.Error = e.state, e.err
		e.mu.Unlock()
		return st
	}

	if plan != nil {
		st.ProbeTargets = plan.ProbeTargets()
	}
	if err := e.readDevice(&st); err != nil {
		log.Printf("read device: %v", err)
	}
	st.Routing = readRouting()
	return st
}

func (e *Engine) readDevice(st *Status) error {
	e.wgMu.Lock()
	defer e.wgMu.Unlock()
	if e.wg == nil {
		c, err := wgctrl.New()
		if err != nil {
			return err
		}
		e.wg = c
	}
	d, err := e.wg.Device(Name)
	if err != nil {
		e.wg.Close()
		e.wg = nil
		return err
	}
	for _, p := range d.Peers {
		peer := Peer{Rx: p.ReceiveBytes, Tx: p.TransmitBytes}
		if p.Endpoint != nil {
			peer.Endpoint = p.Endpoint.String()
		}
		if p.LastHandshakeTime.Unix() > 0 {
			peer.LastHandshake = p.LastHandshakeTime.UnixMilli()
		}
		st.Peers = append(st.Peers, peer)
		st.Rx += peer.Rx
		st.Tx += peer.Tx
		st.LastHandshake = max(st.LastHandshake, peer.LastHandshake)
	}
	return nil
}

// Poke sends one byte into the tunnel. WireGuard only talks when there is
// something to send, so this is what triggers a handshake or a sign of life.
func (e *Engine) Poke() error {
	e.mu.Lock()
	s := e.sess
	e.mu.Unlock()
	if s == nil {
		return errors.New("not running")
	}
	targets := s.Plan.ProbeTargets()
	if len(targets) == 0 {
		return nil
	}
	c, err := net.DialTimeout("udp", netip.AddrPortFrom(targets[0], 9).String(), time.Second)
	if err != nil {
		return err
	}
	defer c.Close()
	_, err = c.Write([]byte{0})
	return err
}

func buildConfig(p protocol.UpParams) (*conf.Config, policy.Plan, *protocol.Error) {
	cfg, err := conf.FromWgQuick(p.Config, Name)
	if err != nil {
		// ParseError carries the offending text, which may be a key.
		why := "it could not be parsed"
		var pe *conf.ParseError
		if errors.As(err, &pe) {
			why = "WireGuard rejected one of its values"
		}
		return nil, policy.Plan{}, protocol.Errorf("invalid_config", "the configuration is not valid: %s", why)
	}
	if len(cfg.Peers) == 0 {
		return nil, policy.Plan{}, protocol.Errorf("invalid_config", "the configuration has no [Peer] section")
	}
	// Commands embedded in a profile are never executed.
	cfg.Interface.PreUp, cfg.Interface.PostUp = "", ""
	cfg.Interface.PreDown, cfg.Interface.PostDown = "", ""

	t := policy.Tunnel{Addresses: cfg.Interface.Addresses, DNS: cfg.Interface.DNS, RoutesOff: cfg.Interface.TableOff}
	for _, peer := range cfg.Peers {
		t.Peers = append(t.Peers, peer.AllowedIPs)
	}
	plan, err := policy.Build(t, policy.Options{KillSwitch: p.KillSwitch, ProtectIPv6: p.ProtectIPv6, DNS: p.ParsedDNS})
	switch {
	case errors.Is(err, policy.ErrDNSRequired):
		return nil, plan, protocol.Errorf("dns_required", "%v", err)
	case errors.Is(err, policy.ErrKillSwitchMultiPeer):
		return nil, plan, protocol.Errorf("kill_switch_unsupported", "%v", err)
	case err != nil:
		return nil, plan, protocol.Errorf("invalid_config", "%v", err)
	}
	cfg.Interface.Addresses = plan.Addresses
	cfg.Interface.DNS = plan.DNS
	for i := range cfg.Peers {
		cfg.Peers[i].AllowedIPs = plan.Peers[i]
	}
	// Packets that are too big for the network to the server get split up or
	// lost, which is slow. At the default size WireGuard's own choice is fine,
	// and it keeps following the network adapter.
	if m := uint16(p.MTU); m != 0 && (m < cfg.Interface.MTU || cfg.Interface.MTU == 0 && m < protocol.MaxMTU) {
		cfg.Interface.MTU = m
	}
	return cfg, plan, nil
}

// writeConfig stores the profile encrypted with DPAPI for LocalSystem, inside a
// directory only LocalSystem and Administrators can open. The clear text never
// reaches the disk.
func (e *Engine) writeConfig(cfg *conf.Config) error {
	if err := e.PrepareDataDir(); err != nil {
		return err
	}
	b, err := dpapi.Encrypt([]byte(cfg.ToWgQuick()), Name)
	if err != nil {
		return err
	}
	return os.WriteFile(e.configPath(), b, 0o600)
}

func (e *Engine) saveSession() {
	e.mu.Lock()
	b, err := json.Marshal(e.sess)
	e.mu.Unlock()
	if err == nil {
		err = os.WriteFile(e.sessionPath(), b, 0o600)
	}
	if err != nil {
		log.Printf("save session: %v", err)
	}
}

// run executes the bundled wireguard.exe with fixed arguments. No shell.
func (e *Engine) run(ctx context.Context, args ...string) (string, error) {
	var out bytes.Buffer
	cmd := exec.CommandContext(ctx, e.exe, args...)
	cmd.Stdout, cmd.Stderr = &out, &out
	cmd.SysProcAttr = &windows.SysProcAttr{HideWindow: true, CreationFlags: windows.CREATE_NO_WINDOW}
	err := cmd.Run()
	s := strings.TrimSpace(out.String())
	if err != nil && s != "" {
		err = fmt.Errorf("%s", s)
	}
	return s, err
}

func withService(f func(*mgr.Service) error) error {
	m, err := mgr.Connect()
	if err != nil {
		return err
	}
	defer m.Disconnect()
	s, err := m.OpenService(serviceName)
	if err != nil {
		return err
	}
	defer s.Close()
	return f(s)
}

func queryService() (st svc.Status, err error) {
	err = withService(func(s *mgr.Service) (err error) {
		st, err = s.Query()
		return
	})
	return
}

func serviceExists() (bool, error) {
	err := withService(func(*mgr.Service) error { return nil })
	if errors.Is(err, windows.ERROR_SERVICE_DOES_NOT_EXIST) {
		return false, nil
	}
	return err == nil, err
}

func setManualStart() error {
	return withService(func(s *mgr.Service) error {
		c, err := s.Config()
		if err != nil {
			return err
		}
		c.StartType = mgr.StartManual
		return s.UpdateConfig(c)
	})
}

func stopService(ctx context.Context) error {
	return withService(func(s *mgr.Service) error {
		for {
			st, err := s.Query()
			if err != nil {
				return err
			}
			if st.State == svc.Stopped {
				return nil
			}
			// A service that is still starting may refuse; keep asking.
			if st.State != svc.StopPending {
				_, _ = s.Control(svc.Stop)
			}
			if err := sleep(ctx, 100*time.Millisecond); err != nil {
				return err
			}
		}
	})
}

func waitGone(ctx context.Context) error {
	for {
		ok, err := serviceExists()
		if err == nil && !ok {
			return nil
		}
		if err := sleep(ctx, 100*time.Millisecond); err != nil {
			return err
		}
	}
}

func waitRunning(ctx context.Context) *protocol.Error {
	for {
		st, err := queryService()
		if err != nil {
			return protocol.Errorf("engine_failed", "the tunnel service disappeared: %v", err)
		}
		switch st.State {
		case svc.Running:
			return nil
		case svc.Stopped:
			if perr := exitError(st); perr != nil {
				return perr
			}
			return protocol.Errorf("engine_failed", "the tunnel service stopped while starting")
		}
		if sleep(ctx, 100*time.Millisecond) != nil {
			return protocol.Errorf("engine_timeout", "WireGuard did not finish starting in time")
		}
	}
}

// exitError translates the exit codes documented in wireguard-windows
// services/errors.go. Constants are copied because that package has no stable
// API; the numbering is part of the service's external behaviour.
func exitError(st svc.Status) *protocol.Error {
	switch {
	case st.ServiceSpecificExitCode != 0:
		switch st.ServiceSpecificExitCode {
		case 2:
			return protocol.Errorf("invalid_config", "WireGuard could not load the configuration")
		case 3:
			return protocol.Errorf("adapter_failed", "WireGuard could not create its network adapter")
		case 4:
			return protocol.Errorf("endpoint_unresolved", "the server's host name could not be resolved")
		case 5:
			return protocol.Errorf("firewall_failed", "WireGuard could not enable its firewall rules")
		case 6, 7, 10:
			return protocol.Errorf("adapter_failed", "WireGuard could not configure its network adapter")
		}
		return protocol.Errorf("engine_failed", "the tunnel service stopped (WireGuard code %d)", st.ServiceSpecificExitCode)
	case st.Win32ExitCode == 0 || st.Win32ExitCode == uint32(windows.ERROR_SERVICE_NEVER_STARTED):
		return nil
	case st.Win32ExitCode >= 11001 && st.Win32ExitCode <= 11004: // WSAHOST_NOT_FOUND … WSANO_DATA
		return protocol.Errorf("endpoint_unresolved", "the server's host name could not be resolved")
	}
	return protocol.Errorf("engine_failed", "the tunnel service stopped: %v", windows.Errno(st.Win32ExitCode))
}

func sleep(ctx context.Context, d time.Duration) error {
	select {
	case <-ctx.Done():
		return ctx.Err()
	case <-time.After(d):
		return nil
	}
}

// OtherTunnels lists WireGuard tunnels on this PC that DUO does not manage.
func OtherTunnels() []string {
	m, err := mgr.Connect()
	if err != nil {
		return nil
	}
	defer m.Disconnect()
	names, err := m.ListServices()
	if err != nil {
		return nil
	}
	var out []string
	for _, n := range names {
		if rest, ok := strings.CutPrefix(n, "WireGuardTunnel$"); ok && rest != Name {
			out = append(out, rest)
		}
	}
	return out
}

// EngineLog returns the newest lines the official engine logged for DUO's
// tunnel. The ring buffer is shared with the WireGuard app if it is installed,
// so lines about other tunnels are left out.
func (e *Engine) EngineLog(lines int) []string {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	out, err := e.run(ctx, "/dumplog")
	if err != nil {
		return nil
	}
	var keep []string
	for _, l := range strings.Split(out, "\n") {
		if strings.Contains(l, "["+Name+"]") {
			keep = append(keep, strings.TrimSpace(l))
		}
	}
	if len(keep) > lines {
		keep = keep[len(keep)-lines:]
	}
	return keep
}

// removeDeadDriverEntry deletes the "wireguard" driver registration that
// Windows keeps after the driver package is gone. It is left alone if the
// driver file still exists or the driver is loaded.
func removeDeadDriverEntry() error {
	m, err := mgr.Connect()
	if err != nil {
		return err
	}
	defer m.Disconnect()
	s, err := m.OpenService("wireguard")
	if errors.Is(err, windows.ERROR_SERVICE_DOES_NOT_EXIST) {
		return nil
	} else if err != nil {
		return err
	}
	defer s.Close()
	st, err := s.Query()
	if err != nil {
		return err
	}
	c, err := s.Config()
	if err != nil {
		return err
	}
	winDir, err := windows.GetSystemWindowsDirectory()
	if err != nil {
		return err
	}
	file := strings.TrimPrefix(c.BinaryPathName, `\??\`)
	if rest, ok := strings.CutPrefix(strings.ToLower(file), `\systemroot\`); ok {
		file = filepath.Join(winDir, rest)
	} else if !filepath.IsAbs(file) {
		file = filepath.Join(winDir, file)
	}
	if _, err := os.Stat(file); st.State != svc.Stopped || !os.IsNotExist(err) {
		return fmt.Errorf("still in use: %s", file)
	}
	return s.Delete()
}

// Purge removes everything DUO put on the system. Used by the uninstaller.
func (e *Engine) Purge() error {
	if perr := e.Down(); perr != nil {
		return perr
	}
	if pf, err := windows.KnownFolderPath(windows.FOLDERID_ProgramFiles, 0); err == nil {
		root := filepath.Join(pf, "WireGuard")
		// Leave the driver and its log alone if the WireGuard app is installed.
		if _, err := os.Stat(filepath.Join(root, "wireguard.exe")); os.IsNotExist(err) && len(OtherTunnels()) == 0 {
			ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
			defer cancel()
			if _, err := e.run(ctx, "/removedriver"); err != nil {
				log.Printf("remove driver: %v", err)
			} else if err := removeDeadDriverEntry(); err != nil {
				log.Printf("remove driver entry: %v", err)
			}
			_ = os.Remove(filepath.Join(root, "Data", "log.bin"))
			// These only succeed when empty, so nothing of the user's is lost.
			_ = os.Remove(filepath.Join(root, "Data"))
			_ = os.Remove(root)
		}
	}
	return os.RemoveAll(e.dataDir)
}
