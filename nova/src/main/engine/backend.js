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

function loadWin32() {
  const koffi = require('koffi');
  const user32 = koffi.load('user32.dll');
  const kernel32 = koffi.load('kernel32.dll');
  const winmm = koffi.load('winmm.dll');

  const SendInput = user32.func('uint32_t __stdcall SendInput(uint32_t cInputs, void *pInputs, int cbSize)');
  const GetCursorPos = user32.func('int __stdcall GetCursorPos(void *lpPoint)');
  const SetCursorPos = user32.func('int __stdcall SetCursorPos(int X, int Y)');
  const GetAsyncKeyState = user32.func('int16_t __stdcall GetAsyncKeyState(int vKey)');
  const GetSystemMetrics = user32.func('int __stdcall GetSystemMetrics(int nIndex)');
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
