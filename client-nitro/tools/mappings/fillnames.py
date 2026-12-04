import pickle, re, sys
C = pickle.load(open('/home/claude/maptools/yarn.pkl', 'rb'))
def resolve(owner, named, desc):
    c = C.get(owner)
    if not c: return None, 'no class ' + owner
    kind = 'methods' if desc.startswith('(') else 'fields'
    hits = [(k, v) for k, v in c[kind].items() if k[0] == named]
    exact = [v for k, v in hits if k[1] == desc]
    if exact: return exact[0], c['named']
    return None, '%s %s: candidates %s' % (c['named'], named, hits)
path = sys.argv[1]; s = open(path).read(); bad = 0
def sub(m):
    global bad
    owner, named, desc = m.group(1), m.group(3), m.group(4)
    inter, info = resolve(owner, named, desc)
    if not inter:
        bad += 1; print('UNRESOLVED', m.group(0), info); return m.group(0)
    print('%-28s %-18s -> %s  (%s)' % (info.split('/')[-1], named, inter, owner))
    return '{"%s", "%s", "%s", "%s"}' % (owner, inter, named, desc)
s2 = re.sub(r'\{"([^"]+)", (null|"[^"]*"), "([^"]+)", "([^"]+)"\}', sub, s)
if '--write' in sys.argv and not bad: open(path, 'w').write(s2); print('written')
print('unresolved', bad)
