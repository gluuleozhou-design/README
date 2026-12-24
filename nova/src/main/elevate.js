'use strict';
// Relaunch NOVA with administrator rights (Windows shows its own UAC prompt).

function relaunchElevated() {
  if (process.platform !== 'win32') return false;
  const koffi = require('koffi');
  const ShellExecuteW = koffi.load('shell32.dll').func(
    'intptr_t __stdcall ShellExecuteW(void *hwnd, str16 op, str16 file, str16 args, str16 dir, int show)');
  // The portable build runs from a temp folder; start the original exe instead.
  const exe = process.env.PORTABLE_EXECUTABLE_FILE || process.execPath;
  return Number(ShellExecuteW(null, 'runas', exe, null, null, 1)) > 32;
}

module.exports = { relaunchElevated };
