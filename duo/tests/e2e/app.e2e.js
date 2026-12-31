'use strict';
// Installs the real DUO-Setup.exe, drives the installed DUO.exe through its own
// window, and checks traffic, updating and uninstalling. Windows, elevated.
//   node tests/e2e/app.e2e.js <DUO-Setup.exe> <duo-testserver.exe> <screenshot folder>
const assert = require('node:assert/strict');
const { execFileSync, spawn, spawnSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright-core');
const L = require('./lib');

const [setup, serverExe, shotDir] = process.argv.slice(2).map((p) => path.resolve(p));
const HIDDEN = 'http://203.0.113.10/'; // exists only behind the VPN
const dir = path.join(process.env.ProgramFiles, 'DUO');
const exe = path.join(dir, 'DUO.exe');
const data = path.join(process.env.APPDATA, 'DUO');
const startMenu = path.join(process.env.ProgramData, 'Microsoft', 'Windows', 'Start Menu', 'Programs', 'DUO.lnk');
const desktop = path.join(process.env.PUBLIC, 'Desktop', 'DUO.lnk');
const RUN = 'HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run';
fs.mkdirSync(shotDir, { recursive: true });

const r = new L.Runner('app');
let browser; let page; let proc;

/** Starts DUO as a user would, plus a port to drive its window. */
async function launch(args = []) {
  const t0 = Date.now();
  proc = spawn(exe, ['--remote-debugging-port=9333', ...args], { detached: true, stdio: 'ignore' });
  await attach();
  await page.waitForSelector('.overview');
  return Date.now() - t0;
}
async function attach() {
  browser = await L.eventually(() => chromium.connectOverCDP('http://127.0.0.1:9333', { timeout: 2000 }).catch(() => null), 20000);
  assert.ok(browser, 'DUO did not start');
  page = browser.contexts()[0].pages()[0] ?? await browser.contexts()[0].waitForEvent('page');
  page.setDefaultTimeout(8000);
}
async function kill() {
  await browser?.close().catch(() => {});
  spawnSync('taskkill', ['/F', '/IM', 'DUO.exe']);
  browser = null;
  await L.eventually(() => !running(), 5000);
}
const running = (name = 'DUO.exe') => execFileSync('tasklist', ['/NH', '/FO', 'CSV'], { encoding: 'utf8' }).includes(`"${name}`);

async function shot(name) {
  await page.waitForTimeout(400);
  const cdp = await page.context().newCDPSession(page);
  const { width, height } = await page.evaluate(() => ({ width: innerWidth, height: innerHeight }));
  const { data: png } = await cdp.send('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: 0, width, height, scale: 2 } });
  await cdp.detach();
  fs.writeFileSync(path.join(shotDir, `${name}.png`), Buffer.from(png, 'base64'));
}
/** The whole Windows desktop, for the installer and the native window frame. */
function desktopShot(name) {
  L.ps(`Add-Type -AssemblyName System.Windows.Forms,System.Drawing
    $b = [System.Windows.Forms.Screen]::PrimaryScreen.Bounds
    $i = New-Object System.Drawing.Bitmap $b.Width, $b.Height
    [System.Drawing.Graphics]::FromImage($i).CopyFromScreen($b.Location, [System.Drawing.Point]::Empty, $b.Size)
    $i.Save('${path.join(shotDir, `${name}.png`)}')`);
}

const go = (name) => page.click(`nav button:has-text("${name}")`);
const label = () => page.textContent('.dial-label');
const status = () => page.textContent('.info .row >> nth=0 >> dd');
const row = (n) => page.textContent(`.info .row:has(dt:has-text("${n}")) dd`);
const until = async (text, ms = 20000) => assert.equal(await L.eventually(async () => ((await label()) === text ? text : null), ms) ?? await label(), text);
async function add(type, name, location, conf, extra = {}) {
  await go('Servers');
  await page.click('button:has-text("Add a server") >> nth=0');
  await page.click(`.choice:has-text("${type}")`);
  await page.click('summary:has-text("Paste")');
  await page.fill('textarea', conf);
  await page.click('text=Use this text');
  await page.fill('.modal .field-row:has-text("Name") input', name);
  await page.fill('.modal .field-row:has-text("Location") input', location);
  if (extra.provider) await page.fill('.modal .field-row:has-text("Provider") input', extra.provider);
  if (extra.shot) await shot(extra.shot);
  await page.click('.modal button:has-text("Save server")');
  await page.waitForSelector('dialog', { state: 'detached' });
}
const pick = async (name) => { await go('Overview'); await page.selectOption('[aria-label="Selected server"]', { label: name }); };

/** Presses button `id` in an installer window, once it is there and enabled. */
const press = (title, id, ms = 30000) => L.eventually(() => L.ps(`Add-Type -Namespace W -Name U -MemberDefinition '
    [DllImport("user32.dll", CharSet=CharSet.Unicode)] public static extern IntPtr FindWindow(string c, string t);
    [DllImport("user32.dll")] public static extern IntPtr GetDlgItem(IntPtr h, int id);
    [DllImport("user32.dll")] public static extern bool IsWindowEnabled(IntPtr h);
    [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);'
  foreach ($t in '${title}', '${title} ') { # some installer pages add a space to the title
    $h = [W.U]::FindWindow('#32770', $t); $b = [W.U]::GetDlgItem($h, ${id})
    if ($h -ne [IntPtr]::Zero -and $b -ne [IntPtr]::Zero -and [W.U]::IsWindowEnabled($b)) { [void][W.U]::PostMessage($h, 0x111, [IntPtr]${id}, $b); 'ok'; break } }`) === 'ok', ms, 500);

const windowOpen = (title) => L.ps(`@(Get-Process | Where-Object { $_.MainWindowTitle.Trim() -eq '${title}' }).Count`) !== '0';

(async () => {
  const phys = L.physical();
  const [fullPort, splitPort, deadPort] = await L.freePorts(3);
  const full = new L.Server(serverExe, { port: fullPort, token: 'full' });
  const split = new L.Server(serverExe, { port: splitPort, allowed: '10.66.0.0/24, 203.0.113.0/24', dns: false, token: 'split' });
  await Promise.all([full.start(), split.start()]);

  await r.step('the installer shows its options and installs', async () => {
    const p = spawn(setup, [], { stdio: 'ignore' });
    const exited = new Promise((res) => { p.on('exit', () => res('exited')); });
    assert.ok(await L.eventually(() => windowOpen('DUO Setup'), 30000, 500), 'no installer window');
    await L.wait(800);
    desktopShot('installer-1-options');
    assert.ok(await press('DUO Setup', 1), 'no Install button');
    assert.ok(await L.eventually(() => L.serviceState('DUOHelper') === 'STOPPED' && fs.existsSync(startMenu), 90000, 1000), 'service or Start menu entry missing');
    await L.wait(2000);
    desktopShot('installer-2-finish');
    assert.ok(await press('DUO Setup', 1), 'no Finish button');
    assert.equal(await Promise.race([exited, L.wait(15000).then(() => 'open')]), 'exited');
    assert.ok(await L.eventually(running, 15000), '"Run DUO" did not start the app');
    await kill();
  }, 150000);
  spawnSync('taskkill', ['/F', '/IM', path.basename(setup)]); // only finds something if the step above failed

  await r.step('files, shortcuts, service and permissions are right', async () => {
    for (const f of [exe, desktop, startMenu, path.join(dir, 'resources', 'bin', 'wireguard.exe'), path.join(dir, 'licenses', 'README.txt')]) assert.ok(fs.existsSync(f), `${f} missing`);
    assert.equal(fs.existsSync(path.join(dir, 'resources', 'elevate.exe')), false);
    assert.match(execFileSync('sc.exe', ['qc', 'DUOHelper'], { encoding: 'utf8' }), /DEMAND_START/);
    const writable = L.ps(`$bad = 'S-1-5-32-545','S-1-1-0','S-1-5-11','S-1-5-4'
      foreach ($f in '${dir}','${exe}','${path.join(dir, 'resources', 'bin', 'duo-service.exe')}') {
        foreach ($a in (Get-Acl $f).GetAccessRules($true,$true,[System.Security.Principal.SecurityIdentifier])) {
          if ($a.AccessControlType -eq 'Allow' -and $bad -contains $a.IdentityReference.Value -and ([int]$a.FileSystemRights -band 0xD0156)) { "$f $($a.IdentityReference) $($a.FileSystemRights)" } } }`);
    assert.equal(writable, '', 'normal users must not be able to change installed files');
    assert.equal(L.ps(`(Get-AuthenticodeSignature '${path.join(dir, 'resources', 'bin', 'wireguard.exe')}').Status`), 'Valid');
    const { getCurrentFuseWire, FuseV1Options: F } = await import('@electron/fuses');
    const wire = await getCurrentFuseWire(exe);
    const on = (f) => wire[f] === 49;
    assert.deepEqual([F.RunAsNode, F.EnableNodeOptionsEnvironmentVariable, F.EnableNodeCliInspectArguments, F.EnableEmbeddedAsarIntegrityValidation, F.OnlyLoadAppFromAsar].map(on), [false, false, false, true, true]);
    const kb = Number(L.ps(`(Get-ItemProperty 'HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*' | Where-Object DisplayName -eq 'DUO').EstimatedSize`));
    assert.ok(kb > 0, 'missing from Installed apps');
    return `installer ${(fs.statSync(setup).size / 1e6).toFixed(0)} MB, installed ${(kb / 1024).toFixed(0)} MB`;
  });

  await r.step('starts, and is ready for a first server', async () => {
    const ms = await launch();
    assert.equal(await label(), 'Connect');
    assert.equal(await page.evaluate(() => typeof require + typeof process), 'undefinedundefined');
    await L.wait(1500);
    desktopShot('app-window');
    await shot('01-first-start');
    return `window ready after ${ms} ms`;
  });

  await r.step('refuses a broken profile and saves valid ones', async () => {
    await go('Servers');
    await page.click('button:has-text("Add a server") >> nth=0');
    await page.click('.choice:has-text("Self-hosted")');
    await page.click('summary:has-text("Paste")');
    await page.fill('textarea', full.conf.replace(/PrivateKey = .*/, 'PrivateKey = nonsense'));
    await page.click('text=Use this text');
    assert.match(await page.textContent('.modal .inline-error'), /key/i);
    await shot('02-invalid-profile');
    await page.click('.modal button:has-text("Cancel")');
    await add('Self-hosted', 'Home Network', 'Living room', full.conf, { shot: '03-save-server' });
    await add('Remote', 'Work files', 'Utrecht', split.conf, { provider: 'Example provider' });
    await add('Self-hosted', 'Old server', '', full.conf.replace(`:${fullPort}`, `:${deadPort}`));
    const raw = fs.readFileSync(path.join(data, 'servers.dat'));
    const key = /PrivateKey = (\S+)/.exec(full.conf)[1];
    assert.equal(raw.includes(key), false, 'the private key must not be readable on disk');
    assert.equal(raw.includes('Home Network'), false);
  });

  await r.step('Test tells which servers answer', async () => {
    await go('Servers');
    const card = (n) => page.locator('.server', { hasText: n });
    for (const n of ['Home Network', 'Old server']) await card(n).locator('summary').click();
    await card('Home Network').locator('button:has-text("Test")').click();
    await card('Home Network').locator('text=Reachable').waitFor();
    await card('Old server').locator('button:has-text("Test")').click();
    await card('Old server').locator('text=No answer').waitFor({ timeout: 15000 });
    await card('Old server').locator('summary').click();
    await page.click('button:has-text("Find fastest")');
    await card('Home Network').locator('.tag:has-text("Fastest")').waitFor({ timeout: 20000 });
    assert.match(await page.textContent('#toasts'), /Home Network answered first, in [\d.]+ ms/);
    await shot('04-servers');
  });

  await r.step('Connect protects all traffic', async () => {
    await pick('Home Network');
    assert.equal(await L.httpGet(HIDDEN, { timeout: 1500 }), null);
    await page.click('.core');
    await until('Protected');
    assert.match((await L.httpGet(HIDDEN)).body, /^full 10\.66\.0\.2:/);
    assert.equal(await status(), 'Connected');
    assert.equal(await row('Routing'), 'All traffic');
    const speeds = [];
    for (let i = 0; i < 6; i++) { for (let j = 0; j <= i % 3; j++) await L.httpGet(`${HIDDEN}bytes`); await L.wait(500); speeds.push(await row('Download')); }
    await L.eventually(async () => !(await row('Ping')).startsWith('--'), 8000);
    assert.ok(speeds.some((v) => /^[\d.]+ [MG]bps$/.test(v)), `download speeds shown: ${speeds}`);
    assert.match(await row('Ping'), /^[\d.]+ ms/);
    await page.mouse.move(5, 400);
    await shot('05-protected');
    return `${speeds.join(', ')} down, ping ${await row('Ping')}`;
  }, 45000);

  await r.step('the leak check runs from Diagnostics', async () => {
    await page.click('#status-line');
    await page.click('button:has-text("Run leak check")');
    await page.waitForSelector('.checks >> nth=1 >> .check', { timeout: 25000 });
    const text = await page.textContent('.checks >> nth=1');
    assert.equal(await page.locator('.checks >> nth=1 >> .bad').count(), 0, text);
    await shot('06-diagnostics');
    assert.equal((await page.textContent('.log')).includes(/PrivateKey = (\S+)/.exec(full.conf)[1]), false);
  }, 40000);

  await r.step('hidden in the tray it stays connected and uses little', async () => {
    L.ps(`(Get-Process DUO | Where-Object MainWindowHandle -ne 0 | Select-Object -First 1).CloseMainWindow()`);
    await L.wait(2500);
    assert.ok(running());
    assert.equal(L.ps('@(Get-Process DUO | Where-Object MainWindowHandle -ne 0).Count'), '0', 'the window should be hidden');
    assert.match((await L.httpGet(HIDDEN)).body, /^full/);
    // While this test is attached, Chromium treats the page as visible and keeps drawing it.
    await browser.close();
    const m = JSON.parse(L.ps(`$names = 'DUO','duo-service','wireguard'
      function T { $h = @{}; Get-Process $names -ErrorAction SilentlyContinue | ForEach-Object { $h[$_.Id] = $_.TotalProcessorTime.TotalMilliseconds }; $h }
      $kind = @{}; Get-CimInstance Win32_Process | Where-Object { $_.Name -match '^(DUO|duo-service|wireguard)\\.exe$' } | ForEach-Object {
        $kind[[int]$_.ProcessId] = if ($_.CommandLine -match '--type=(\\S+)') { $Matches[1] } elseif ($_.Name -eq 'DUO.exe') { 'main' } else { $_.Name -replace '\\.exe$' } }
      $periods = foreach ($i in 1..3) {
        $a = T; Start-Sleep 6; $b = T; $sum = 0; $busy = @()
        foreach ($id in $b.Keys) { $ms = $b[$id] - [double]$a[$id]; $sum += $ms; if ($ms -gt 0) { $busy += "$($kind[$id]) $([math]::Round($ms)) ms" } }
        @{ cpu = $sum / 60; busy = $busy -join ', ' }
      }
      $mb = (Get-CimInstance Win32_PerfFormattedData_PerfProc_Process | Where-Object { $_.Name -match '^(DUO|duo-service|wireguard)(#|$)' } | Measure-Object WorkingSetPrivate -Sum).Sum / 1MB
      @{ periods = @($periods); mb = $mb; n = @(Get-Process $names -ErrorAction SilentlyContinue).Count } | ConvertTo-Json -Depth 4`));
    m.cpu = m.periods.reduce((n, p) => n + p.cpu, 0) / m.periods.length;
    const detail = m.periods.map((p) => `${p.cpu.toFixed(2)}% (${p.busy || 'nothing'})`).join('; ');
    spawn(exe, [], { stdio: 'ignore' }); // starting it again shows the window
    assert.ok(await L.eventually(() => L.ps('@(Get-Process DUO | Where-Object MainWindowHandle -ne 0).Count') !== '0', 8000));
    await attach();
    await go('Overview');
    assert.equal(await status(), 'Connected');
    assert.ok(m.cpu < 2, `idle CPU ${detail}`);
    return `${detail} of one core, ${m.mb.toFixed(0)} MB private memory in ${m.n} processes`;
  }, 60000);

  await r.step('Disconnect restores the normal connection', async () => {
    await go('Overview');
    await page.click('.core');
    await until('Connect');
    assert.equal(await L.httpGet(HIDDEN, { timeout: 1500 }), null);
    assert.equal(await L.tcp('www.microsoft.com', 443), true);
  });

  await r.step('a server that does not answer gives a clear error', async () => {
    await go('Settings');
    await page.selectOption('.setting:has-text("Connection timeout") select', '5');
    await pick('Old server');
    await page.click('.core');
    await page.waitForSelector('.notice.bad:not([hidden])', { timeout: 20000 });
    assert.equal(await status(), 'Error');
    await shot('07-no-answer');
    assert.equal(await L.tcp('www.microsoft.com', 443), true, 'internet must work after a failed attempt');
    return page.textContent('.notice strong');
  }, 40000);

  await r.step('the kill switch, turned on in Settings, blocks everything outside the VPN', async () => {
    await go('Settings');
    await page.click('.setting:has-text("Kill switch") .switch');
    await page.waitForSelector('dialog');
    await shot('08-kill-switch');
    await page.click('dialog .btn.primary');
    await L.wait(300);
    await shot('09-settings');
    await pick('Home Network');
    await page.click('.core');
    await until('Protected');
    assert.equal(await L.tcp('www.microsoft.com', 443, { localAddress: phys.ip }), false, 'traffic left outside the VPN');
    full.stop();
    assert.ok(await L.eventually(async () => (await row('Routing')) === 'Blocked', 60000, 500), 'the app did not notice the dead server');
    await shot('10-blocked');
    assert.equal(await L.tcp('www.microsoft.com', 443, { localAddress: phys.ip }), false);
    await page.click('.notice button:has-text("Disconnect")');
    await until('Connect');
    assert.equal(await L.tcp('www.microsoft.com', 443), true, 'internet must return after Disconnect');
    await full.start();
  }, 110000);

  await r.step('start with Windows is registered and history is shown', async () => {
    await go('Settings');
    await page.click('.setting:has-text("Launch on Windows startup") .switch');
    const v = await L.eventually(() => L.ps(`(Get-ItemProperty '${RUN}' -Name DUO -ErrorAction SilentlyContinue).DUO`), 3000);
    assert.match(v, /DUO\.exe.*--autostart/);
    await go('Connections');
    assert.ok(await page.locator('tbody tr').count() >= 2);
    await shot('11-connections');
    await go('About');
    await shot('12-about');
    await page.click('button:has-text("Set up your own server")');
    await page.waitForSelector('.guide h2');
    assert.equal(await page.locator('.guide h1').count(), 0, 'the title is shown twice');
    await shot('13-guide');
    await page.click('.modal button:has-text("Close")');
    return v;
  });

  await r.step('running Setup again while connected updates cleanly and keeps data', async () => {
    await pick('Home Network');
    await page.click('.core');
    await until('Protected');
    fs.rmSync(desktop); // the user removed it; an update must not bring it back
    await browser.close().catch(() => {});
    execFileSync(setup, ['/S'], { stdio: 'inherit' });
    assert.equal(running(), false);
    assert.equal(L.serviceState('DUOHelper'), 'STOPPED');
    assert.equal(L.serviceState('WireGuardTunnel$DUO'), 'absent');
    assert.equal(await L.tcp('www.microsoft.com', 443), true);
    assert.equal(fs.existsSync(desktop), false, 'the desktop shortcut came back');
    assert.ok(fs.existsSync(startMenu));
    assert.ok(L.ps(`(Get-ItemProperty '${RUN}').DUO`));
    await launch();
    assert.equal(await row('Server'), 'Home Network');
    await page.click('.core');
    await until('Protected');
    assert.match((await L.httpGet(HIDDEN)).body, /^full/);
  }, 150000);

  await r.step('uninstalling while connected with the kill switch on leaves nothing behind', async () => {
    await browser.close().catch(() => {});
    execFileSync(path.join(dir, 'Uninstall DUO.exe'), ['/S'], { stdio: 'inherit' });
    assert.ok(await L.eventually(() => !fs.existsSync(dir), 90000, 1000), `left in ${dir}: ${fs.existsSync(dir) && fs.readdirSync(dir)}; open windows: ${L.ps("(Get-Process | Where-Object MainWindowTitle | ForEach-Object MainWindowTitle) -join ', '")}`);
    // The uninstaller removes shortcuts and registry entries after the folder.
    assert.ok(await L.eventually(() => !running('Un_') && !running('Au_'), 30000), 'the uninstaller is still running');
    assert.equal(running(), false);
    for (const s of ['DUOHelper', 'WireGuardTunnel$DUO', 'wireguard']) assert.equal(L.serviceState(s), 'absent', s);
    assert.equal(fs.existsSync(startMenu), false);
    assert.equal(L.ps(`(Get-ItemProperty '${RUN}' -Name DUO -ErrorAction SilentlyContinue).DUO`), '');
    assert.equal(L.ps(`@(Get-ItemProperty 'HKLM:\\Software\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\*' | Where-Object DisplayName -eq 'DUO').Count`), '0');
    assert.equal(L.ps(`@(Get-NetAdapter -IncludeHidden | Where-Object InterfaceDescription -like '*WireGuard*').Count`), '0');
    assert.equal(L.ps(`@(Get-NetFirewallRule | Where-Object DisplayName -like '*DUO*').Count`), '0');
    assert.equal(await L.tcp('www.microsoft.com', 443), true, 'internet must work after uninstalling');
    assert.ok(fs.existsSync(path.join(data, 'servers.dat')), 'a silent uninstall keeps saved servers');
  }, 150000);

  await r.step('installed again, saved servers are still there; the uninstaller can delete them', async () => {
    execFileSync(setup, ['/S'], { stdio: 'inherit' });
    assert.ok(fs.existsSync(desktop), 'a new installation adds the desktop shortcut');
    await launch();
    assert.equal(await row('Server'), 'Home Network');
    await kill();
    spawn(path.join(dir, 'Uninstall DUO.exe'), [], { stdio: 'ignore', detached: true });
    const title = 'DUO Uninstall';
    assert.ok(await L.eventually(() => windowOpen(title), 30000, 500), 'no uninstaller window');
    await L.wait(800);
    desktopShot('uninstaller-1');
    assert.ok(await press(title, 1), 'no Uninstall button');
    await L.wait(4000);
    desktopShot('uninstaller-2-question');
    assert.ok(await press(title, 6, 60000), 'no question about saved servers'); // Yes
    assert.ok(await L.eventually(() => !fs.existsSync(dir), 60000, 1000));
    assert.equal(fs.existsSync(data), false, 'saved data should be gone');
    assert.ok(await press(title, 1), 'no Finish button');
    assert.ok(await L.eventually(() => !windowOpen(title), 15000), 'the uninstaller did not close');
    assert.equal(L.serviceState('DUOHelper'), 'absent');
    assert.deepEqual([startMenu, desktop].filter(fs.existsSync), []);
  }, 200000);

  full.stop(); split.stop();
  r.finish();
})().catch((e) => { console.error(e); process.exit(1); });
