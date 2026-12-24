// A stand-in for a game: a topmost window that counts clicks the three ways
// games read the mouse. Usage: game-probe.exe <seconds> <fps> <out.txt>
//   msg    WM_xBUTTONDOWN window messages (Minecraft / GLFW style)
//   raw    WM_INPUT raw mouse button-down events
//   frame  held/not held, sampled once per rendered frame after pumping messages
//          (the usual game loop; a press that starts and ends inside one frame is lost)
#include <windows.h>
#include <stdio.h>
#include <stdlib.h>

static long msgDown, rawDown, frame;
static int held;

static LRESULT CALLBACK proc(HWND h, UINT m, WPARAM w, LPARAM l) {
  if (m == WM_LBUTTONDOWN || m == WM_LBUTTONDBLCLK) msgDown++;
  if (m == WM_LBUTTONDOWN || m == WM_LBUTTONDBLCLK) held = 1;
  if (m == WM_LBUTTONUP) held = 0;
  if (m == WM_INPUT) {
    RAWINPUT ri; UINT n = sizeof ri;
    if (GetRawInputData((HRAWINPUT)l, RID_INPUT, &ri, &n, sizeof(RAWINPUTHEADER)) != (UINT)-1 &&
        ri.header.dwType == RIM_TYPEMOUSE && (ri.data.mouse.usButtonFlags & RI_MOUSE_LEFT_BUTTON_DOWN)) rawDown++;
  }
  return DefWindowProcA(h, m, w, l);
}

int main(int argc, char **argv) {
  double secs = atof(argv[1]), fps = atof(argv[2]);
  WNDCLASSA c = {0};
  c.lpfnWndProc = proc; c.hInstance = GetModuleHandleA(0); c.lpszClassName = "NovaGameProbe";
  RegisterClassA(&c);
  int W = GetSystemMetrics(SM_CXSCREEN), H = GetSystemMetrics(SM_CYSCREEN);
  HWND h = CreateWindowExA(WS_EX_TOPMOST, "NovaGameProbe", "Game Probe", WS_POPUP | WS_VISIBLE, 0, 0, W, H, 0, 0, c.hInstance, 0);
  SetForegroundWindow(h); SetFocus(h);
  RAWINPUTDEVICE rid = {1, 2, 0, h}; RegisterRawInputDevices(&rid, 1, sizeof rid);
  timeBeginPeriod(1);
  LARGE_INTEGER f, t0, t; QueryPerformanceFrequency(&f); QueryPerformanceCounter(&t0);
  int was = 0; double next = 0;
  for (;;) {
    MSG m;
    while (PeekMessageA(&m, 0, 0, 0, PM_REMOVE)) DispatchMessageA(&m);
    if (held && !was) frame++;
    was = held;
    SetCursorPos(W / 2, H / 2);              // camera lock, like any first-person game
    next += 1 / fps;
    double now;
    do {
      Sleep(1);
      QueryPerformanceCounter(&t);
      now = (double)(t.QuadPart - t0.QuadPart) / f.QuadPart;
    } while (now < next);
    if (now >= secs) break;
  }
  FILE *o = fopen(argv[3], "w");
  fprintf(o, "{\"msg\":%ld,\"raw\":%ld,\"frame\":%ld,\"stuck\":%d}", msgDown, rawDown, frame, was);
  fclose(o);
  return 0;
}
