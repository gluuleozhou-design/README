'use strict';
(function () {
  const h = document.getElementById('h');
  const v = document.getElementById('v');
  const badge = document.getElementById('badge');
  const coords = document.getElementById('coords');

  window.addEventListener('mousemove', (e) => {
    h.style.display = v.style.display = badge.style.display = 'block';
    h.style.top = e.clientY + 'px';
    v.style.left = e.clientX + 'px';
    const flipX = e.clientX + 190 > window.innerWidth;
    const flipY = e.clientY + 100 > window.innerHeight;
    badge.style.left = (flipX ? e.clientX - 180 : e.clientX + 18) + 'px';
    badge.style.top = (flipY ? e.clientY - 90 : e.clientY + 18) + 'px';
  });
  window.addEventListener('mouseleave', () => { h.style.display = v.style.display = badge.style.display = 'none'; });
  window.nova.onPickCursor((p) => { coords.textContent = p.x + ', ' + p.y; });
  window.addEventListener('mousedown', (e) => {
    e.preventDefault();
    if (e.button === 0) window.nova.pickDone();
    else window.nova.pickCancel();
  });
  window.addEventListener('keydown', (e) => { if (e.key === 'Escape') window.nova.pickCancel(); });
  window.addEventListener('contextmenu', (e) => e.preventDefault());
})();
