// Package service hosts the engine as the on-demand Windows service "DUOHelper".
package service

import (
	"bufio"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/svc"
	"golang.org/x/sys/windows/svc/mgr"

	"duo/engine/internal/pipe"
	"duo/engine/internal/protocol"
	"duo/engine/internal/tunnel"
)

const (
	Name        = "DUOHelper"
	displayName = "DUO VPN Helper"
	description = "Starts and stops WireGuard tunnels for the DUO app. Runs only while DUO is open or connected."

	// With no app connected and no tunnel, the helper exits after this long.
	idleExit = 60 * time.Second
	// If the app vanishes without disconnecting, the tunnel is removed after
	// this long, unless the user's kill switch is on.
	orphanGrace = 45 * time.Second

	// Interactive users may query and start the service, not stop or change it.
	serviceSDDL = "D:(A;;CCLCSWRPWPDTLOCRRC;;;SY)(A;;CCDCLCSWRPWPDTLOCRSDRCWDWO;;;BA)(A;;CCLCSWRPLOCRRC;;;IU)"
)

// ring keeps the newest helper log lines in memory for the diagnostics page.
type ring struct {
	mu    sync.Mutex
	lines []string
}

func (r *ring) Write(b []byte) (int, error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	r.lines = append(r.lines, strings.TrimRight(string(b), "\r\n"))
	if len(r.lines) > 400 {
		r.lines = append([]string(nil), r.lines[len(r.lines)-400:]...)
	}
	return len(b), nil
}

func (r *ring) tail(n int) []string {
	r.mu.Lock()
	defer r.mu.Unlock()
	return append([]string{}, r.lines[max(0, len(r.lines)-n):]...)
}

type host struct {
	version string
	client  string
	engine  *tunnel.Engine
	log     *ring
}

// Run is the service entry point.
func Run(version, client string) error {
	dir, err := exeDir()
	if err != nil {
		return err
	}
	r := &ring{}
	log.SetOutput(r)
	log.SetFlags(log.LstdFlags | log.LUTC)
	return svc.Run(Name, &host{version: version, client: client, engine: tunnel.New(dir), log: r})
}

func (h *host) Execute(_ []string, req <-chan svc.ChangeRequest, out chan<- svc.Status) (bool, uint32) {
	out <- svc.Status{State: svc.StartPending}
	p, err := pipe.Listen(h.client)
	if err != nil {
		log.Print(err)
		return false, uint32(windows.ERROR_PIPE_BUSY)
	}
	log.Printf("helper %s ready", h.version)
	const accepts = svc.AcceptStop | svc.AcceptShutdown
	out <- svc.Status{State: svc.Running, Accepts: accepts}

	done := make(chan struct{})
	go func() {
		defer close(done)
		h.engine.Adopt()
		h.serve(p)
	}()

	running := true
	for running {
		select {
		case <-done:
			running = false
		case c := <-req:
			switch c.Cmd {
			case svc.Interrogate:
				out <- c.CurrentStatus
			case svc.Stop, svc.Shutdown:
				running = false
			}
		}
	}
	out <- svc.Status{State: svc.StopPending, WaitHint: 45000}
	p.Shutdown()
	<-done
	// Stopping the helper always restores normal networking.
	if perr := h.engine.Down(); perr != nil {
		log.Print(perr)
	}
	p.Close()
	return false, 0
}

// serve handles clients one at a time until shutdown or idle exit.
func (h *host) serve(p *pipe.Pipe) {
	for {
		timer := h.armOrphanTimer(p)
		err := p.Accept()
		timer.Stop()
		if err != nil {
			var rej *pipe.RejectedError
			if errors.As(err, &rej) {
				log.Print(err)
				continue
			}
			if !errors.Is(err, pipe.ErrClosed) {
				log.Printf("accept: %v", err)
			}
			return
		}
		log.Print("app connected")
		h.session(p)
		p.Disconnect()
		log.Print("app disconnected")
	}
}

// armOrphanTimer decides what happens while no app is connected.
func (h *host) armOrphanTimer(p *pipe.Pipe) *time.Timer {
	d := idleExit
	if h.engine.Active() {
		if h.engine.KillSwitchActive() {
			log.Print("app gone; the kill switch is on, so the tunnel stays up")
			return time.NewTimer(0)
		}
		d = orphanGrace
	}
	return time.AfterFunc(d, func() {
		if h.engine.Active() {
			log.Print("app gone; removing the tunnel")
		}
		p.Shutdown() // Execute tears the tunnel down and exits
	})
}

func (h *host) session(p *pipe.Pipe) {
	ctx, cancel := context.WithCancel(context.Background())
	var wg sync.WaitGroup
	defer wg.Wait()
	defer cancel()

	var wmu sync.Mutex
	reply := func(r protocol.Response) {
		b, err := json.Marshal(r)
		if err != nil {
			b, _ = json.Marshal(protocol.Response{ID: r.ID, Error: protocol.Errorf("internal", "could not encode the reply")})
		}
		wmu.Lock()
		defer wmu.Unlock()
		_, _ = p.Write(append(b, '\n'))
	}

	sc := bufio.NewScanner(p)
	sc.Buffer(make([]byte, 0, 64<<10), protocol.MaxLine)
	inflight := make(chan struct{}, 8)
	for sc.Scan() {
		req, perr := protocol.ParseRequest(sc.Bytes())
		if perr != nil {
			reply(protocol.Response{ID: req.ID, Error: perr})
			continue
		}
		// Handled concurrently so "down" can interrupt an "up" in progress.
		inflight <- struct{}{}
		wg.Add(1)
		go func() {
			defer func() { <-inflight; wg.Done() }()
			res, perr := h.handle(ctx, req)
			if perr != nil {
				reply(protocol.Response{ID: req.ID, Error: perr})
				return
			}
			reply(protocol.Response{ID: req.ID, Result: res})
		}()
	}
	if err := sc.Err(); err != nil && !errors.Is(err, io.EOF) && !errors.Is(err, pipe.ErrClosed) {
		log.Printf("session: %v", err)
	}
}

func (h *host) handle(ctx context.Context, r protocol.Request) (any, *protocol.Error) {
	switch r.Method {
	case "hello":
		return map[string]any{"version": h.version, "protocol": protocol.Version}, nil
	case "up":
		p, perr := protocol.ParseUp(r.Params)
		if perr != nil {
			return nil, perr
		}
		if perr := h.engine.Up(ctx, p); perr != nil {
			return nil, perr
		}
		return h.engine.Status(), nil
	case "down":
		if perr := h.engine.Down(); perr != nil {
			return nil, perr
		}
		return h.engine.Status(), nil
	case "status":
		return h.engine.Status(), nil
	case "poke":
		if err := h.engine.Poke(); err != nil {
			return nil, protocol.Errorf("poke_failed", "%v", err)
		}
		return true, nil
	case "log":
		p, perr := protocol.ParseLog(r.Params)
		if perr != nil {
			return nil, perr
		}
		return map[string]any{
			"helper":       h.log.tail(p.Lines),
			"engine":       h.engine.EngineLog(p.Lines),
			"otherTunnels": tunnel.OtherTunnels(),
		}, nil
	}
	return nil, protocol.Errorf("bad_request", "unknown method")
}

// Install registers the helper. Called by the installer, already elevated.
func Install(client string) error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	if client, err = filepath.Abs(client); err != nil {
		return err
	}
	if _, err := os.Stat(client); err != nil {
		return fmt.Errorf("the DUO app was not found: %w", err)
	}
	if err := remove(); err != nil {
		return err
	}
	if err := tunnel.New(filepath.Dir(exe)).PrepareDataDir(); err != nil {
		return fmt.Errorf("create data directory: %w", err)
	}

	m, err := mgr.Connect()
	if err != nil {
		return err
	}
	defer m.Disconnect()
	s, err := m.CreateService(Name, exe, mgr.Config{
		ServiceType:  windows.SERVICE_WIN32_OWN_PROCESS,
		StartType:    mgr.StartManual,
		ErrorControl: mgr.ErrorNormal,
		DisplayName:  displayName,
		Description:  description,
		Dependencies: []string{"Nsi", "TcpIp", "BFE"},
	}, "run", "--client", client)
	if err != nil {
		return fmt.Errorf("create service: %w", err)
	}
	defer s.Close()
	// If the helper crashes, restart it so it can re-adopt the tunnel.
	if err := s.SetRecoveryActions([]mgr.RecoveryAction{
		{Type: mgr.ServiceRestart, Delay: time.Second},
		{Type: mgr.ServiceRestart, Delay: 5 * time.Second},
		{Type: mgr.NoAction},
	}, 3600); err != nil {
		return err
	}
	sd, err := windows.SecurityDescriptorFromString(serviceSDDL)
	if err != nil {
		return err
	}
	dacl, _, err := sd.DACL()
	if err != nil {
		return err
	}
	return windows.SetSecurityInfo(s.Handle, windows.SE_SERVICE, windows.DACL_SECURITY_INFORMATION, nil, nil, dacl, nil)
}

// Uninstall stops and removes the helper, its tunnel and its data.
func Uninstall() error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	e1 := remove()
	e2 := tunnel.New(filepath.Dir(exe)).Purge()
	return errors.Join(e1, e2)
}

// remove stops and deletes the service, waiting until it is really gone.
func remove() error {
	m, err := mgr.Connect()
	if err != nil {
		return err
	}
	defer m.Disconnect()
	s, err := m.OpenService(Name)
	if errors.Is(err, windows.ERROR_SERVICE_DOES_NOT_EXIST) {
		return nil
	} else if err != nil {
		return err
	}
	deadline := time.Now().Add(60 * time.Second)
	for {
		st, err := s.Query()
		if err != nil || st.State == svc.Stopped {
			break
		}
		if time.Now().After(deadline) {
			s.Close()
			return errors.New("the DUO helper service did not stop")
		}
		if st.State != svc.StopPending {
			_, _ = s.Control(svc.Stop)
		}
		time.Sleep(150 * time.Millisecond)
	}
	err = s.Delete()
	s.Close()
	if err != nil && !errors.Is(err, windows.ERROR_SERVICE_MARKED_FOR_DELETE) {
		return err
	}
	for time.Now().Before(deadline) {
		s, err := m.OpenService(Name)
		if errors.Is(err, windows.ERROR_SERVICE_DOES_NOT_EXIST) {
			return nil
		}
		if err == nil {
			s.Close()
		}
		time.Sleep(150 * time.Millisecond)
	}
	return errors.New("the old DUO helper service is still marked for deletion; restart Windows and try again")
}

func exeDir() (string, error) {
	exe, err := os.Executable()
	return filepath.Dir(exe), err
}
