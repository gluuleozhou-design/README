'use strict';
// Platform backend for the click engine.
//
// On Windows this binds straight to user32/kernel32/winmm through Koffi (a
// prebuilt N-API FFI module), so every click is a direct SendInput() call with
// no helper process, no PowerShell and no per-click marshalling: the INPUT
// array lives in a preallocated Buffer that is handed to SendInput as-is.
//
// Anywhere else a mock backend is used (the GUI and the timing engine still run
// so the app can be developed and measured on Linux/macOS; no clicks are sent).

const IS_WIN = process.platform === 'win32';

// ---- Win32 constants ------------------------------------------------------
const INPUT_MOUSE = 0;
const MOUSEEVENTF = {
  MOVE: 0x0001,
  LEFTDOWN: 0x0002, LEFTUP: 0x0004,
  RIGHTDOWN: 0x0008, RIGHTUP: 0x0010,
  MIDDLEDOWN: 0x0020, MIDDLEUP: 0x0040,
  XDOWN: 0x0080, XUP: 0x0100,
};
const XBUTTON1 = 0x0001;
const XBUTTON2 = 0x0002;
const THREAD_PRIORITY_HIGHEST = 2;
const THREAD_PRIORITY_TIME_CRITICAL = 15;
const CREATE_WAITABLE_TIMER_HIGH_RESOLUTION = 0x00000002;
const TIMER_ALL_ACCESS = 0x1f0003;
const INFINITE = 0xffffffff;

// sizeof(INPUT) on x64: DWORD type (4) + pad (4) + MOUSEINPUT (32) = 40.
// MOUSEINPUT: LONG dx @8, LONG dy @12, DWORD mouseData @16, DWORD dwFlags @20,
//             DWORD time @24, pad @28, ULONG_PTR dwExtraInfo @32.
// On 32-bit Windows: type (4) + MOUSEINPUT (24) = 28.
const IS_64 = process.arch === 'x64' || process.arch === 'arm64';
const INPUT_SIZE = IS_64 ? 40 : 28;
const OFF = IS_64
  ? { type: 0, dx: 8, dy: 12, data: 16, flags: 20, time: 24, extra: 32 }
  : { type: 0, dx: 4, dy: 8, data: 12, flags: 16, time: 20, extra: 24 };
const NOVA_TAG = 0x4e4f5641; // 'NOVA' in dwExtraInfo so injected events are identifiable

function buttonFlags(button) {
  switch (button) {
    case 'right': return { down: MOUSEEVENTF.RIGHTDOWN, up: MOUSEEVENTF.RIGHTUP, data: 0 };
    case 'middle': return { down: MOUSEEVENTF.MIDDLEDOWN, up: MOUSEEVENTF.MIDDLEUP, data: 0 };
    case 'x1': return { down: MOUSEEVENTF.XDOWN, up: MOUSEEVENTF.XUP, data: XBUTTON1 };
    case 'x2': return { down: MOUSEEVENTF.XDOWN, up: MOUSEEVENTF.XUP, data: XBUTTON2 };
    default: return { down: MOUSEEVENTF.LEFTDOWN, up: MOUSEEVENTF.LEFTUP, data: 0 };
  }
}

/**
 * Build a Buffer holding `pairs` consecutive (down, up) INPUT records.
 * Records 2i are "down", 2i+1 are "up".
 */
function buildInputBuffer(button, pairs) {
  const f = buttonFlags(button);
  const buf = Buffer.alloc(INPUT_SIZE * pairs * 2);
  for (let i = 0; i < pairs * 2; i++) {
    const base = i * INPUT_SIZE;
    buf.writeUInt32LE(INPUT_MOUSE, base + OFF.type);
    buf.writeInt32LE(0, base + OFF.dx);
    buf.writeInt32LE(0, base + OFF.dy);
    buf.writeUInt32LE(f.data, base + OFF.data);
    buf.writeUInt32LE(i % 2 === 0 ? f.down : f.up, base + OFF.flags);
    buf.writeUInt32LE(0, base + OFF.time);
    buf.writeUInt32LE(NOVA_TAG, base + OFF.extra);
  }
  return buf;
}

/** Two relative moves that cancel out (+1px, -1px). */
function buildNudgeBuffer() {
  const buf = Buffer.alloc(INPUT_SIZE * 2);
  for (let i = 0; i < 2; i++) {
    const base = i * INPUT_SIZE;
    buf.writeUInt32LE(INPUT_MOUSE, base + OFF.type);
    buf.writeInt32LE(i === 0 ? 1 : -1, base + OFF.dx);
    buf.writeUInt32LE(MOUSEEVENTF.MOVE, base + OFF.flags);
    buf.writeUInt32LE(NOVA_TAG, base + OFF.extra);
  }
  return buf;
}

/** Bind a function that may not exist on older Windows versions. */
function optional(lib, proto) {
  try { return lib.func(proto); } catch (_) { return null; }
}

function loadWin32() {
  const koffi = require('koffi');
  const user32 = koffi.load('user32.dll');
  const kernel32 = koffi.load('kernel32.dll');
  const winmm = koffi.load('winmm.dll');
  const advapi32 = koffi.load('advapi32.dll');

  const SendInput = user32.func('uint32_t __stdcall SendInput(uint32_t cInputs, void *pInputs, int cbSize)');
  const GetCursorPos = user32.func('int __stdcall GetCursorPos(void *lpPoint)');
  const SetCursorPos = user32.func('int __stdcall SetCursorPos(int X, int Y)');
  const GetAsyncKeyState = user32.func('int16_t __stdcall GetAsyncKeyState(int vKey)');
  const GetSystemMetrics = user32.func('int __stdcall GetSystemMetrics(int nIndex)');
  // POINT is passed by value; on x64 that is one 64-bit register (x low, y high).
  const WindowFromPoint = user32.func('void * __stdcall WindowFromPoint(int64_t pt)');
  const GetWindowThreadProcessId = user32.func('uint32_t __stdcall GetWindowThreadProcessId(void *hWnd, void *pid)');
  const GetForegroundWindow = user32.func('void * __stdcall GetForegroundWindow()');
  const GetWindowTextW = user32.func('int __stdcall GetWindowTextW(void *hWnd, void *str, int max)');
  const timeBeginPeriod = winmm.func('uint32_t __stdcall timeBeginPeriod(uint32_t uPeriod)');
  const timeEndPeriod = winmm.func('uint32_t __stdcall timeEndPeriod(uint32_t uPeriod)');
  const GetCurrentThread = kernel32.func('void * __stdcall GetCurrentThread()');
  const SetThreadPriority = kernel32.func('int __stdcall SetThreadPriority(void *hThread, int nPriority)');
  const CreateWaitableTimerExW = kernel32.func(
    'void * __stdcall CreateWaitableTimerExW(void *attrs, void *name, uint32_t flags, uint32_t access)');
  const SetWaitableTimer = kernel32.func(
    'int __stdcall SetWaitableTimer(void *hTimer, void *dueTime, int period, void *fn, void *arg, int resume)');
  const WaitForSingleObject = kernel32.func('uint32_t __stdcall WaitForSingleObject(void *h, uint32_t ms)');
  const CloseHandle = kernel32.func('int __stdcall CloseHandle(void *h)');

  const GetCurrentProcess = kernel32.func('void * __stdcall GetCurrentProcess()');
  const SetPriorityClass = kernel32.func('int __stdcall SetPriorityClass(void *hProcess, uint32_t cls)');
  const SetProcessInformation = optional(kernel32,
    'int __stdcall SetProcessInformation(void *hProcess, int cls, void *info, uint32_t size)');
  const OpenProcess = kernel32.func('void * __stdcall OpenProcess(uint32_t access, int inherit, uint32_t pid)');
  const QueryFullProcessImageNameW = kernel32.func(
    'int __stdcall QueryFullProcessImageNameW(void *hProcess, uint32_t flags, void *name, void *size)');
  const OpenProcessToken = advapi32.func('int __stdcall OpenProcessToken(void *hProcess, uint32_t access, void *token)');
  const GetTokenInformation = advapi32.func(
    'int __stdcall GetTokenInformation(int64_t token, int cls, void *info, uint32_t len, void *ret)');
  const CloseTokenHandle = kernel32.func('int __stdcall CloseHandle(int64_t h)');

  const pidBuf = Buffer.alloc(4);
  const nudge = buildNudgeBuffer();

  function windowPid(hwnd) {
    if (!hwnd) return 0;
    pidBuf.writeUInt32LE(0, 0);
    GetWindowThreadProcessId(hwnd, pidBuf);
    return pidBuf.readUInt32LE(0);
  }

  /** true / false, or null when Windows will not let us look (= more privileged). */
  function processElevated(hProcess) {
    const tok = Buffer.alloc(8);
    if (!OpenProcessToken(hProcess, 0x0008 /* TOKEN_QUERY */, tok)) return null;
    const token = tok.readBigInt64LE(0);
    const info = Buffer.alloc(4), ret = Buffer.alloc(4);
    const ok = GetTokenInformation(token, 20 /* TokenElevation */, info, 4, ret);
    CloseTokenHandle(token);
    return ok ? info.readUInt32LE(0) !== 0 : null;
  }

  // Windows 11 stops honouring 1 ms timers and lowers the CPU speed of a process
  // whose windows are covered or minimized, which is exactly the situation while
  // a game is in front. Opt this process out of both.
  function disableThrottling() {
    if (!SetProcessInformation) return false;
    const st = Buffer.alloc(12);
    st.writeUInt32LE(1, 0); // PROCESS_POWER_THROTTLING_CURRENT_VERSION
    st.writeUInt32LE(0x1 | 0x4, 4); // control EXECUTION_SPEED | IGNORE_TIMER_RESOLUTION
    st.writeUInt32LE(0, 8); // both off
    if (SetProcessInformation(GetCurrentProcess(), 4 /* ProcessPowerThrottling */, st, 12)) return true;
    st.writeUInt32LE(0x1, 4); // Windows 10 only knows EXECUTION_SPEED
    return !!SetProcessInformation(GetCurrentProcess(), 4, st, 12);
  }

  const point = Buffer.alloc(8);
  const due = Buffer.alloc(8);

  // A high-resolution waitable timer (Windows 10 1803+) sleeps with ~0.5 ms
  // accuracy without spinning. Fall back to a classic timer when unavailable.
  let timer = null;
  let hiResTimer = false;
  function ensureTimer() {
    if (timer) return;
    timer = CreateWaitableTimerExW(null, null, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION, TIMER_ALL_ACCESS);
    hiResTimer = !!timer;
    if (!timer) timer = CreateWaitableTimerExW(null, null, 0, TIMER_ALL_ACCESS);
  }

  return {
    name: 'win32',
    real: true,
    get hiResTimer() { ensureTimer(); return hiResTimer; },
    INPUT_SIZE,
    buildInputBuffer,
    /** Send `count` INPUT records from `buf` starting at record `first`. */
    send(buf, first, count) {
      if (count <= 0) return 0;
      const view = first === 0 ? buf : buf.subarray(first * INPUT_SIZE);
      return SendInput(count, view, INPUT_SIZE);
    },
    getCursor() {
      if (!GetCursorPos(point)) return null;
      return { x: point.readInt32LE(0), y: point.readInt32LE(4) };
    },
    setCursor(x, y) { SetCursorPos(x | 0, y | 0); },
    /** Is the topmost window at this screen point one of ours? */
    ownWindowAt(x, y) {
      const packed = (BigInt(y | 0) << 32n) | BigInt((x | 0) >>> 0);
      return windowPid(WindowFromPoint(packed)) === process.pid;
    },
    /** Tiny move that nets to zero, so apps notice a SetCursorPos jump. */
    nudge() { SendInput(2, nudge, INPUT_SIZE); },
    disableThrottling,
    /** High process priority while clicking, normal otherwise. */
    boostProcess(on) { SetPriorityClass(GetCurrentProcess(), on ? 0x80 : 0x20); },
    selfElevated() { return processElevated(GetCurrentProcess()) === true; },
    /** What the user is currently looking at: { own, pid, exe, title, elevated }. */
    foreground() {
      const hwnd = GetForegroundWindow();
      const pid = windowPid(hwnd);
      if (!pid) return null;
      if (pid === process.pid) return { own: true, pid };
      const text = Buffer.alloc(512);
      const n = GetWindowTextW(hwnd, text, 255);
      const title = text.toString('utf16le', 0, Math.max(0, n) * 2);
      let exe = '';
      let elevated = true; // cannot even be opened: more privileged than us
      const h = OpenProcess(0x1000 /* PROCESS_QUERY_LIMITED_INFORMATION */, 0, pid);
      if (h) {
        const name = Buffer.alloc(2048), size = Buffer.alloc(4);
        size.writeUInt32LE(1023, 0);
        if (QueryFullProcessImageNameW(h, 0, name, size)) {
          exe = name.toString('utf16le', 0, size.readUInt32LE(0) * 2).split('\\').pop();
        }
        elevated = processElevated(h) !== false;
        CloseHandle(h);
      }
      return { own: false, pid, exe, title, elevated };
    },
    /** Raw GetAsyncKeyState: down now, or tapped since the last call. */
    keyState(vk) {
      const v = GetAsyncKeyState(vk);
      return { down: (v & 0x8000) !== 0, tapped: (v & 1) !== 0 };
    },
    keyDown(vk) { return (GetAsyncKeyState(vk) & 0x8000) !== 0; },
    swapButtons() { return GetSystemMetrics(23 /* SM_SWAPBUTTON */) !== 0; },
    timerBegin() { timeBeginPeriod(1); },
    timerEnd() { timeEndPeriod(1); },
    boostThread(exact) {
      SetThreadPriority(GetCurrentThread(), exact ? THREAD_PRIORITY_TIME_CRITICAL : THREAD_PRIORITY_HIGHEST);
    },
    /** Sleep the current thread for `ms` (fractional) using the waitable timer. */
    sleepPrecise(ms) {
      ensureTimer();
      if (!timer) return false;
      // Relative due time in 100 ns units, expressed as a negative value.
      due.writeBigInt64LE(-BigInt(Math.max(1, Math.round(ms * 10000))), 0);
      if (!SetWaitableTimer(timer, due, 0, null, null, 0)) return false;
      WaitForSingleObject(timer, INFINITE);
      return true;
    },
    dispose() {
      if (timer) { CloseHandle(timer); timer = null; }
    },
  };
}

function loadMock() {
  // Same surface, no side effects. Counts what would have been sent.
  let sent = 0;
  return {
    name: 'mock',
    real: false,
    hiResTimer: false,
    INPUT_SIZE,
    buildInputBuffer,
    send(_buf, _first, count) { sent += count; return count; },
    getCursor() { return { x: -99999, y: -99999 }; },
    setCursor() {},
    ownWindowAt() { return true; },
    nudge() {},
    disableThrottling() { return false; },
    boostProcess() {},
    selfElevated() { return false; },
    foreground() { return null; },
    keyState() { return { down: false, tapped: false }; },
    keyDown() { return false; },
    swapButtons() { return false; },
    timerBegin() {},
    timerEnd() {},
    boostThread() {},
    sleepPrecise() { return false; },
    dispose() {},
    get sent() { return sent; },
  };
}

function loadBackend() {
  if (IS_WIN && process.env.NOVA_FORCE_MOCK !== '1') return loadWin32();
  return loadMock();
}

module.exports = { loadBackend, buildInputBuffer, buttonFlags, INPUT_SIZE, OFF, NOVA_TAG };
