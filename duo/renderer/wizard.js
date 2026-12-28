import { h, icon, button, modal } from './ui.js';

/** Setup in three steps: type, profile file, name. Resolves with the new profile. */
export function wizard(ctx, type) {
  return modal('Add a server', (close, fill) => {
    let fromFirst = false;

    const choose = () => {
      fromFirst = true;
      const option = (t, ic, title, text) => h('button', { type: 'button', class: 'choice', onclick: () => { type = t; fill(source()); } }, icon(ic, 26), h('strong', {}, title), h('span', {}, text));
      return [
        h('p', { class: 'muted' }, 'Where does the VPN server run?'),
        h('div', { class: 'choices' },
          option('self-hosted', 'home', 'Self-hosted', 'A server you control: a home PC, a Raspberry Pi, or a machine you rent.'),
          option('remote', 'link', 'Remote', 'A server someone else runs, such as a VPN provider or your workplace.')),
        h('div', { class: 'actions' }, button('Cancel', () => close())),
      ];
    };

    const source = () => {
      const error = h('p', { class: 'inline-error', role: 'alert', hidden: true });
      const text = h('textarea', { rows: 8, spellcheck: false, maxLength: 60000, placeholder: '[Interface]\nPrivateKey = …\nAddress = …\n\n[Peer]\nPublicKey = …\nAllowedIPs = …\nEndpoint = …', 'aria-label': 'WireGuard profile text' });
      const take = async (promise) => {
        error.hidden = true;
        let r;
        try { r = await promise; } catch { r = { error: { detail: 'The profile could not be read.' } }; }
        if (!r) return;
        if (r.error) { error.textContent = r.error.detail; error.hidden = false; return; }
        text.value = '';
        fill(details(r));
      };
      const paste = h('details', { class: 'paste' }, h('summary', {}, 'Paste the text instead'), text, h('div', { class: 'right' }, button('Use this text', () => take(window.duo.importText(text.value)))));
      return [
        h('p', {}, type === 'remote'
          ? 'Your provider gives you a WireGuard configuration file ending in .conf. Choose that file.'
          : 'Your WireGuard server creates a configuration file for each device, ending in .conf. Choose the one made for this PC.'),
        h('div', { class: 'import' }, button('Choose a .conf file', () => take(window.duo.pickFile()), { kind: 'primary', icon: 'file', autofocus: true }),
          button(type === 'remote' ? 'Where can I get one?' : 'How do I set up a server?', () => { close(); ctx.guide(type === 'remote' ? 'remote' : 'selfHosting'); }, { kind: 'link', icon: 'book' })),
        error, paste,
        h('p', { class: 'muted small' }, 'The file contains a private key. DUO encrypts it with your Windows account and never sends it anywhere. You can delete the original afterwards.'),
        h('div', { class: 'actions' }, fromFirst && button('Back', () => fill(choose())), button('Cancel', () => close())),
      ];
    };

    const details = ({ token, suggestedName, summary }) => {
      const field = (label, input, help) => h('label', { class: 'field-row' }, h('span', {}, label), input, help && h('small', {}, help));
      const name = h('input', { type: 'text', maxLength: 60, required: true, value: suggestedName || '', placeholder: type === 'remote' ? 'Work VPN' : 'Home network', autofocus: true });
      const location = h('input', { type: 'text', maxLength: 60, placeholder: type === 'remote' ? 'Netherlands' : 'Living room' });
      const provider = h('input', { type: 'text', maxLength: 60, placeholder: 'Who runs this server' });
      const access = h('select', {}, h('option', { value: 'unspecified' }, 'Not sure'), h('option', { value: 'free' }, 'Free to use'), h('option', { value: 'paid' }, 'Paid'));
      const save = async () => {
        if (!form.reportValidity()) return;
        error.hidden = true;
        let p;
        try { p = await window.duo.saveProfile({ token, name: name.value, type, location: location.value, provider: type === 'remote' ? provider.value : '', access: type === 'remote' ? access.value : 'unspecified' }); } catch { p = { error: { detail: 'The server could not be saved. Diagnostics has the details.' } }; }
        if (p.error) { error.textContent = p.error.detail; error.hidden = false; return; }
        close(p); // the overview opens with the new server selected
      };
      const error = h('p', { class: 'inline-error', role: 'alert', hidden: true });
      const form = h('form', { onsubmit: (e) => { e.preventDefault(); save(); } },
        field('Name', name),
        field('Location (optional)', location, 'A label for you. DUO does not verify it.'),
        type === 'remote' && field('Provider (optional)', provider),
        type === 'remote' && field('Access', access),
        h('dl', { class: 'facts' },
          h('dt', {}, 'Server'), h('dd', {}, summary.endpoint),
          h('dt', {}, 'Traffic'), h('dd', {}, summary.fullTunnel ? 'All internet traffic uses the VPN' : `Only ${summary.routes.slice(0, 3).join(', ')}${summary.routes.length > 3 ? ' and more' : ''}`),
          h('dt', {}, 'DNS'), h('dd', {}, summary.dns.join(', ') || 'None in this profile')),
        ...summary.warnings.map((w) => h('p', { class: 'warning' }, icon('alert', 18), w)),
        error,
        h('div', { class: 'actions' }, button('Back', () => fill(source())), h('button', { type: 'submit', class: 'btn primary' }, 'Save server')));
      return [h('p', { class: 'success' }, icon('check', 18), 'This is a valid WireGuard profile.'), form];
    };

    return type ? source() : choose();
  }, { wide: true });
}
