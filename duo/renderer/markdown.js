import { h } from './ui.js';

// Renders the bundled guides. Supports exactly what they use: headings,
// paragraphs, lists, tables, fenced code, **bold**, `code` and links (shown as text,
// because the app never opens addresses it did not hard-code).
function inline(text) {
  return text.split(/(\*\*[^*]+\*\*|`[^`]+`|\[[^\]]+\]\([^)]+\))/).filter(Boolean).map((t) => {
    if (t.startsWith('**')) return h('strong', {}, t.slice(2, -2));
    if (t.startsWith('`')) return h('code', {}, t.slice(1, -1));
    const link = /^\[([^\]]+)\]\(([^)]+)\)$/.exec(t);
    return link ? h('span', { class: 'ref', title: link[2] }, link[1]) : t;
  });
}

export function markdown(src) {
  const out = [];
  const lines = src.replace(/\r/g, '').split('\n');
  for (let i = 0; i < lines.length;) {
    const l = lines[i];
    if (!l.trim()) { i++; continue; }
    if (l.startsWith('```')) {
      const code = [];
      for (i++; i < lines.length && !lines[i].startsWith('```'); i++) code.push(lines[i]);
      i++;
      out.push(h('pre', {}, h('code', {}, code.join('\n'))));
      continue;
    }
    const head = /^(#{1,3}) (.*)$/.exec(l);
    if (head) { out.push(h(`h${head[1].length}`, {}, inline(head[2]))); i++; continue; }
    if (l.startsWith('|')) {
      const rows = [];
      for (; i < lines.length && lines[i].startsWith('|'); i++) if (!/^\|[\s:|-]+\|$/.test(lines[i])) rows.push(lines[i].slice(1, -1).split('|').map((c) => c.trim()));
      out.push(h('table', {}, h('thead', {}, h('tr', {}, rows[0].map((c) => h('th', {}, inline(c))))), h('tbody', {}, rows.slice(1).map((r) => h('tr', {}, r.map((c) => h('td', {}, inline(c))))))));
      continue;
    }
    const item = /^(?:(\d+)\.|-) (.*)$/;
    if (item.test(l)) {
      const ordered = /^\d/.test(l);
      const items = [];
      for (; i < lines.length && (item.test(lines[i]) || (/^ {2,}\S/.test(lines[i]) && items.length)); i++) {
        const m = item.exec(lines[i]);
        if (m) items.push(m[2]); else items[items.length - 1] += ` ${lines[i].trim()}`;
      }
      out.push(h(ordered ? 'ol' : 'ul', {}, items.map((t) => h('li', {}, inline(t)))));
      continue;
    }
    const para = [];
    for (; i < lines.length && lines[i].trim() && !/^(#|```|\||- |\d+\. )/.test(lines[i]); i++) para.push(lines[i].trim());
    if (!para.length) para.push(lines[i++]);
    out.push(h('p', {}, inline(para.join(' '))));
  }
  return out;
}
