// Package pipe is a named-pipe server for exactly one client: the DUO app.
//
//   - The pipe lives under \ProtectedPrefix\Administrators, where Windows only
//     lets elevated processes create pipes, so nothing can impersonate the
//     helper and collect private keys.
//   - It has a single instance that is reused, never recreated, so there is no
//     moment at which another process could claim the name.
//   - Remote clients are rejected, and a local client is only accepted if its
//     executable is the installed DUO.exe.
package pipe

import (
	"errors"
	"fmt"
	"io"
	"path/filepath"
	"runtime"
	"strings"
	"unsafe"

	"golang.org/x/sys/windows"
)

const (
	Path = `\\.\pipe\ProtectedPrefix\Administrators\DUO\helper`

	// SYSTEM and Administrators: full. Interactively logged-on users: read and
	// write (they still have to be DUO.exe, see verifyClient).
	sddl = "O:SYG:SYD:P(A;;GA;;;SY)(A;;GA;;;BA)(A;;GRGW;;;IU)"
)

var ErrClosed = errors.New("pipe closed")

type Pipe struct {
	h      windows.Handle
	stop   windows.Handle
	client string // expected executable
}

// Listen creates the pipe. client is the full path of the only executable
// allowed to connect.
func Listen(client string) (*Pipe, error) {
	sd, err := windows.SecurityDescriptorFromString(sddl)
	if err != nil {
		return nil, err
	}
	sa := &windows.SecurityAttributes{Length: uint32(unsafe.Sizeof(windows.SecurityAttributes{})), SecurityDescriptor: sd}
	name, err := windows.UTF16PtrFromString(Path)
	if err != nil {
		return nil, err
	}
	h, err := windows.CreateNamedPipe(name,
		windows.PIPE_ACCESS_DUPLEX|windows.FILE_FLAG_OVERLAPPED|windows.FILE_FLAG_FIRST_PIPE_INSTANCE,
		windows.PIPE_TYPE_BYTE|windows.PIPE_READMODE_BYTE|windows.PIPE_WAIT|windows.PIPE_REJECT_REMOTE_CLIENTS,
		1, 64<<10, 64<<10, 0, sa)
	runtime.KeepAlive(sa)
	if err != nil {
		return nil, fmt.Errorf("create pipe: %w", err)
	}
	stop, err := windows.CreateEvent(nil, 1, 0, nil)
	if err != nil {
		windows.CloseHandle(h)
		return nil, err
	}
	return &Pipe{h: h, stop: stop, client: client}, nil
}

// Shutdown unblocks every pending and future operation.
func (p *Pipe) Shutdown() { _ = windows.SetEvent(p.stop) }

func (p *Pipe) Close() {
	windows.CloseHandle(p.h)
	windows.CloseHandle(p.stop)
}

// Accept waits for the DUO app. Any other process is disconnected at once.
func (p *Pipe) Accept() error {
	for {
		_, err := p.overlapped(func(ov *windows.Overlapped) error { return windows.ConnectNamedPipe(p.h, ov) })
		switch {
		case err == nil, errors.Is(err, windows.ERROR_PIPE_CONNECTED):
		case errors.Is(err, windows.ERROR_NO_DATA), errors.Is(err, windows.ERROR_BROKEN_PIPE):
			p.Disconnect() // client came and went
			continue
		default:
			return err
		}
		if err := p.verifyClient(); err != nil {
			p.Disconnect()
			return &RejectedError{err}
		}
		return nil
	}
}

// RejectedError reports a client that was turned away. Accept may be retried.
type RejectedError struct{ Err error }

func (e *RejectedError) Error() string { return "client rejected: " + e.Err.Error() }

func (p *Pipe) Disconnect() { _ = windows.DisconnectNamedPipe(p.h) }

func (p *Pipe) verifyClient() error {
	var pid uint32
	if err := windows.GetNamedPipeClientProcessId(p.h, &pid); err != nil {
		return err
	}
	proc, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
	if err != nil {
		return err
	}
	defer windows.CloseHandle(proc)
	buf := make([]uint16, 32768)
	n := uint32(len(buf))
	if err := windows.QueryFullProcessImageName(proc, 0, &buf[0], &n); err != nil {
		return err
	}
	got := windows.UTF16ToString(buf[:n])
	if !strings.EqualFold(filepath.Clean(got), filepath.Clean(p.client)) {
		return fmt.Errorf("process %d is not the DUO app", pid)
	}
	return nil
}

func (p *Pipe) Read(b []byte) (int, error) {
	if len(b) == 0 {
		return 0, nil
	}
	n, err := p.overlapped(func(ov *windows.Overlapped) error { return windows.ReadFile(p.h, b, nil, ov) }, &b[0])
	if errors.Is(err, windows.ERROR_BROKEN_PIPE) || errors.Is(err, windows.ERROR_PIPE_NOT_CONNECTED) || errors.Is(err, windows.ERROR_NO_DATA) {
		return int(n), io.EOF
	}
	return int(n), err
}

func (p *Pipe) Write(b []byte) (int, error) {
	total := 0
	for total < len(b) {
		rest := b[total:]
		n, err := p.overlapped(func(ov *windows.Overlapped) error { return windows.WriteFile(p.h, rest, nil, ov) }, &rest[0])
		total += int(n)
		if err != nil {
			return total, err
		}
	}
	return total, nil
}

// overlapped runs one asynchronous operation and waits for it or for Shutdown.
// Memory handed to the kernel is pinned until the operation has finished.
func (p *Pipe) overlapped(start func(*windows.Overlapped) error, bufs ...*byte) (uint32, error) {
	ev, err := windows.CreateEvent(nil, 1, 0, nil)
	if err != nil {
		return 0, err
	}
	defer windows.CloseHandle(ev)
	ov := &windows.Overlapped{HEvent: ev}
	var pin runtime.Pinner
	defer pin.Unpin()
	pin.Pin(ov)
	for _, b := range bufs {
		pin.Pin(b)
	}

	err = start(ov)
	if err != nil && !errors.Is(err, windows.ERROR_IO_PENDING) {
		return 0, err
	}
	var n uint32
	w, werr := windows.WaitForMultipleObjects([]windows.Handle{p.stop, ev}, false, windows.INFINITE)
	if werr != nil || w == windows.WAIT_OBJECT_0 {
		_ = windows.CancelIoEx(p.h, ov)
		_ = windows.GetOverlappedResult(p.h, ov, &n, true)
		if werr != nil {
			return n, werr
		}
		return n, ErrClosed
	}
	err = windows.GetOverlappedResult(p.h, ov, &n, true)
	return n, err
}
