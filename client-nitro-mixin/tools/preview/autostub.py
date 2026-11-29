"""Copy Wraith's sources for the preview and neutralise methods that only fail on stub gaps.

Each round compiles; every method containing an error gets a default body (void: empty,
boolean: false, numbers: 0, else null). Repeats until it compiles. Prints what was stubbed.
"""
import os, re, shutil, subprocess, sys

SRC = '/home/claude/wraith/src/main/java'
DST = '/home/claude/preview/wsrc'
shutil.rmtree(DST, ignore_errors=True)
shutil.copytree(SRC, DST)
# the preview's clock (virtual in video mode) and a log of UI sounds instead of playback
for dp, _, fs in os.walk(DST):
    for fn in fs:
        if not fn.endswith('.java'):
            continue
        fp = os.path.join(dp, fn)
        src = open(fp).read()
        out = src.replace('System.nanoTime()', 'harness.Clock.nano()').replace('System.currentTimeMillis()', 'harness.Clock.millis()')
        if fn == 'UiSounds.java':
            out = out.replace('private static SoundEvent ev(String id) { return SoundEvent.of(Identifier.of("wraith", id)); }',
                              'private static SoundEvent ev(String id) { return harness.Clock.event(id); }')
            out = out.replace('MinecraftClient.getInstance().getSoundManager().play(PositionedSoundInstance.master(ev, p, vol * v));',
                              'harness.Clock.sound(ev, p, vol * v);')
        if out != src:
            open(fp, 'w').write(out)
KEYWORDS = ('if', 'for', 'while', 'switch', 'catch', 'synchronized', 'try', 'else', 'do', 'finally', 'new', 'return')


def blocks(src):
    out, stack = [], []
    i, n, last = 0, len(src), -1
    while i < n:
        c = src[i]
        if src.startswith('//', i):
            i = src.find('\n', i)
            i = n if i < 0 else i
            continue
        if src.startswith('/*', i):
            i = src.find('*/', i + 2) + 2
            continue
        if src.startswith('"""', i):
            i = src.find('"""', i + 3) + 3
            continue
        if c == '"' or c == "'":
            q = c
            i += 1
            while i < n and src[i] != q:
                i += 2 if src[i] == '\\' else 1
            i += 1
            continue
        if c == '{':
            stack.append((i, src[last + 1:i]))
            last = i
        elif c == '}':
            if stack:
                start, header = stack.pop()
                out.append((start, i, header))
            last = i
        elif c == ';':
            last = i
        i += 1
    return out


def clean(header):
    h = re.sub(r'/\*.*?\*/', ' ', header, flags=re.S)
    h = re.sub(r'//[^\n]*', ' ', h)
    return re.sub(r'@\w+(\([^)]*\))?', ' ', h)


def is_method(header):
    h = clean(header).strip()
    if '->' in h or not h.endswith(')') and not re.search(r'\)\s*throws\s+[\w.,\s]+$', h):
        return False
    first = h.split('(')[0].split()
    if not first or first[0] in KEYWORDS or any(k in h.split('(')[0] for k in (' class ', 'interface ', ' enum ', ' record ', '=')):
        return False
    return len(first) >= 1


def default_body(header):
    h = clean(header)
    pre = h.split('(')[0].split()
    if len(pre) < 2:
        return ' '  # constructor
    ret = pre[-2]
    if ret == 'void' or ret in ('public', 'private', 'protected'):
        return ' '
    if ret == 'boolean':
        return ' return false; '
    if ret in ('int', 'long', 'short', 'byte', 'char', 'float', 'double'):
        return ' return 0; '
    return ' return null; '


def compile_all():
    files = []
    for root in ('/home/claude/preview/rt', DST, '/home/claude/preview/harness'):
        for d, _, fs in os.walk(root):
            files += [os.path.join(d, f) for f in fs if f.endswith('.java')]
    open('/tmp/pv-all.txt', 'w').write('\n'.join(files))
    shutil.rmtree('/home/claude/preview/classes', ignore_errors=True)
    os.makedirs('/home/claude/preview/classes')
    r = subprocess.run(['javac', '-nowarn', '-proc:none', '-Xmaxerrs', '100000', '-encoding', 'UTF-8', '-d', '/home/claude/preview/classes', '@/tmp/pv-all.txt'],
                       capture_output=True, text=True)
    return re.findall(r'^(/[^:\n]+\.java):(\d+): error: (.*)$', r.stderr, re.M)


stubbed = []
for rnd in range(12):
    errs = compile_all()
    print(f'round {rnd}: {len(errs)} errors', flush=True)
    if not errs:
        break
    by_file = {}
    for f, line, msg in errs:
        by_file.setdefault(f, set()).add(int(line))
    for f, lines in by_file.items():
        if not f.startswith(DST):
            print('  error outside the client copy:', f, sorted(lines), file=sys.stderr)
            continue
        src = open(f).read()
        bl = blocks(src)
        line_start = [0]
        for k, ch in enumerate(src):
            if ch == '\n':
                line_start.append(k + 1)
        targets = set()
        for ln in lines:
            off = line_start[ln - 1]
            eol = src.find('\n', off)
            cands = [b for b in bl if (b[0] <= off <= b[1] or b[0] <= eol - 1 <= b[1]) and is_method(b[2])]
            if not cands and '/mixin/' in f:
                os.remove(f)
                stubbed.append(f.replace(DST + '/', '') + ': removed (mixin, not needed offline)')
                src = None
                break
            if not cands:
                ls, le = line_start[ln - 1], src.find('\n', line_start[ln - 1])
                L = src[ls:le]
                m = re.match(r'(\s*(?:(?:private|public|protected|static|final)\s+)+)([\w.<>\[\]]+)(\s+\w+\s*=\s*)(.+);\s*(//.*)?$', L)
                if m:
                    t = m.group(2)
                    d = 'false' if t == 'boolean' else '0' if t in ('int', 'long', 'float', 'double', 'short', 'byte', 'char') else 'null'
                    src = src[:ls] + m.group(1) + t + m.group(3) + d + ';' + src[le:]
                    stubbed.append(f.replace(DST + '/', '') + ': field ' + L.strip()[:80])
                    bl = blocks(src)
                    line_start = [0] + [k + 1 for k, ch in enumerate(src) if ch == '\n']
                else:
                    print('  no method around', f.replace(DST + '/', ''), ln, L.strip()[:100], file=sys.stderr)
                continue
            b = min(cands, key=lambda b: b[1] - b[0])
            # keep going outwards while the chosen block sits inside a lambda/anonymous body of another method? fine as is
            targets.add(b)
        if src is None:
            continue
        for s, e, header in sorted(targets, key=lambda b: -b[0]):
            if any(s2 < s and e < e2 for s2, e2, _ in targets):
                continue  # an enclosing method is being replaced anyway
            src = src[:s + 1] + default_body(header) + src[e:]
            name = re.sub(r'\s+', ' ', header.strip())[-90:]
            stubbed.append(f.replace(DST + '/', '') + ': ' + name)
        open(f, 'w').write(src)
open('/home/claude/preview/stubbed.txt', 'w').write('\n'.join(stubbed) + '\n')
print('stubbed methods:', len(stubbed))
