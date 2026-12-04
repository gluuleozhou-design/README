"""Parse yarn's enigma mapping tree: intermediary class -> {named, fields{(named, desc): inter}, methods{...}}."""
import os, re, sys, json
def load(root):
    classes = {}
    for dp, _, fs in os.walk(root):
        for f in fs:
            if not f.endswith('.mapping'): continue
            stack = []
            for line in open(os.path.join(dp, f)):
                if not line.strip() or line.strip().startswith('COMMENT') : continue
                ind = len(line) - len(line.lstrip('\t')); parts = line.split()
                kind = parts[0]
                while stack and stack[-1][0] >= ind: stack.pop()
                if kind == 'CLASS':
                    inter = parts[1]; named = parts[2] if len(parts) > 2 else parts[1]
                    if stack:
                        po = stack[-1][1]; inter = po + '$' + inter.split('$')[-1].split('/')[-1]
                        named = classes[po]['named'] + '$' + named.split('/')[-1]
                    classes.setdefault(inter, {'named': named, 'fields': {}, 'methods': {}})
                    stack.append((ind, inter))
                elif kind in ('FIELD', 'METHOD') and stack and len(parts) >= 4:
                    owner = [s for s in stack if True][-1][1]
                    c = classes[owner]
                    (c['fields'] if kind == 'FIELD' else c['methods'])[(parts[2], parts[3])] = parts[1]
                elif kind in ('FIELD', 'METHOD') and stack and len(parts) == 3 and kind=='METHOD':
                    pass
    return classes
if __name__ == '__main__':
    import pickle
    c = load(sys.argv[1]); pickle.dump(c, open(sys.argv[2], 'wb')); print(len(c))
