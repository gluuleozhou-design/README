// TEST ONLY. Under Wine, user32 calls that reach the display driver hang when
// made on Koffi's private call stack (real Windows does not mind), so forward
// them to an ordinary thread. One lane per calling worker thread.
#include <windows.h>
typedef struct { HANDLE go, done; int op; UINT n; void *p; int cb; POINT pt; void *h; UINT_PTR r; } Lane;
static __thread Lane *lane;
static DWORD WINAPI run(void *a) {
  Lane *l = a;
  for (;;) {
    WaitForSingleObject(l->go, INFINITE);
    if (l->op == 0) l->r = SendInput(l->n, l->p, l->cb);
    if (l->op == 1) l->r = (UINT_PTR)WindowFromPoint(l->pt);
    if (l->op == 2) l->r = (UINT_PTR)GetForegroundWindow();
    if (l->op == 3) l->r = GetWindowTextW(l->h, l->p, l->cb);
    SetEvent(l->done);
  }
}
static Lane *get(void) {
  if (!lane) {
    lane = calloc(1, sizeof *lane);
    lane->go = CreateEventA(0, 0, 0, 0); lane->done = CreateEventA(0, 0, 0, 0);
    CreateThread(0, 0, run, lane, 0, 0);
  }
  return lane;
}
static UINT_PTR call(Lane *l, int op) { l->op = op; SetEvent(l->go); WaitForSingleObject(l->done, INFINITE); return l->r; }
__declspec(dllexport) UINT s_SendInput(UINT n, void *p, int cb) { Lane *l = get(); l->n = n; l->p = p; l->cb = cb; return call(l, 0); }
__declspec(dllexport) void *s_WindowFromPoint(POINT pt) { Lane *l = get(); l->pt = pt; return (void *)call(l, 1); }
__declspec(dllexport) void *s_GetForegroundWindow(void) { return (void *)call(get(), 2); }
__declspec(dllexport) int s_GetWindowTextW(void *h, void *p, int n) { Lane *l = get(); l->h = h; l->p = p; l->cb = n; return call(l, 3); }
