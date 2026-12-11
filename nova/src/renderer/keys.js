'use strict';
// KeyboardEvent.code -> Windows virtual-key code, plus display labels.
(function () {
  const map = {};
  const label = {};
  const add = (code, vk, name) => { map[code] = vk; label[vk] = name; };

  for (let i = 0; i < 26; i++) {
    const ch = String.fromCharCode(65 + i);
    add('Key' + ch, 0x41 + i, ch);
  }
  for (let i = 0; i <= 9; i++) {
    add('Digit' + i, 0x30 + i, String(i));
    add('Numpad' + i, 0x60 + i, 'Num ' + i);
  }
  for (let i = 1; i <= 24; i++) add('F' + i, 0x6f + i, 'F' + i);

  [
    ['Space', 0x20, 'Space'], ['Enter', 0x0d, 'Enter'], ['NumpadEnter', 0x0d, 'Enter'], ['Tab', 0x09, 'Tab'],
    ['Backspace', 0x08, 'Backspace'], ['Insert', 0x2d, 'Insert'], ['Delete', 0x2e, 'Delete'],
    ['Home', 0x24, 'Home'], ['End', 0x23, 'End'], ['PageUp', 0x21, 'Page Up'], ['PageDown', 0x22, 'Page Down'],
    ['ArrowLeft', 0x25, 'Left'], ['ArrowUp', 0x26, 'Up'], ['ArrowRight', 0x27, 'Right'], ['ArrowDown', 0x28, 'Down'],
    ['CapsLock', 0x14, 'Caps Lock'], ['ScrollLock', 0x91, 'Scroll Lock'], ['NumLock', 0x90, 'Num Lock'],
    ['Pause', 0x13, 'Pause'], ['PrintScreen', 0x2c, 'Print Screen'], ['ContextMenu', 0x5d, 'Menu'],
    ['NumpadMultiply', 0x6a, 'Num *'], ['NumpadAdd', 0x6b, 'Num +'], ['NumpadSubtract', 0x6d, 'Num -'],
    ['NumpadDecimal', 0x6e, 'Num .'], ['NumpadDivide', 0x6f, 'Num /'],
    ['Backquote', 0xc0, '`'], ['Minus', 0xbd, '-'], ['Equal', 0xbb, '='], ['BracketLeft', 0xdb, '['],
    ['BracketRight', 0xdd, ']'], ['Backslash', 0xdc, '\\'], ['Semicolon', 0xba, ';'], ['Quote', 0xde, "'"],
    ['Comma', 0xbc, ','], ['Period', 0xbe, '.'], ['Slash', 0xbf, '/'], ['IntlBackslash', 0xe2, '<'],
  ].forEach(([c, v, n]) => add(c, v, n));

  // Mouse buttons usable as hotkeys (left/right are excluded on purpose).
  const mouse = { 1: [0x04, 'Mouse 3'], 3: [0x05, 'Mouse 4'], 4: [0x06, 'Mouse 5'] };

  const MODIFIER_CODES = new Set([
    'ShiftLeft', 'ShiftRight', 'ControlLeft', 'ControlRight', 'AltLeft', 'AltRight', 'MetaLeft', 'MetaRight',
  ]);

  // Virtual-key code of each click button, to prevent a hotkey that the
  // clicker itself would press.
  const BUTTON_VK = { left: 0x01, right: 0x02, middle: 0x04, x1: 0x05, x2: 0x06 };

  window.NovaKeys = {
    fromCode: (code) => (code in map ? { vk: map[code], name: label[map[code]] } : null),
    fromMouse: (button) => (button in mouse ? { vk: mouse[button][0], name: mouse[button][1] } : null),
    isModifier: (code) => MODIFIER_CODES.has(code),
    buttonVk: (b) => BUTTON_VK[b],
  };
})();
