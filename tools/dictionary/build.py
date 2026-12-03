import gzip, json, sys, unicodedata, re
src, out = sys.argv[1], sys.argv[2]
MAX = 3
entries = {}
for line in gzip.open(src, 'rt', encoding='utf-8'):
    if '"lang_code": "pt"' not in line[:300]:
        continue
    e = json.loads(line)
    if e.get('lang_code') != 'pt':
        continue
    word = e['word'].strip()
    if not word or ' ' in word and len(word) > 40:
        continue
    glosses = []
    lemmas = []
    for s in e.get('senses', []):
        for f in s.get('form_of', []):
            if f.get('word') and f['word'] not in lemmas:
                lemmas.append(f['word'])
        g = ' '.join(s.get('glosses', [])).strip()
        g = re.sub(r'\s+', ' ', g)
        if g and g not in glosses:
            glosses.append(g)
        if len(glosses) == MAX:
            break
    if not glosses:
        continue
    pos = e.get('pos_title', '')
    entries.setdefault(word, []).append((pos, glosses, lemmas))
def key(w):
    return ''.join(c for c in unicodedata.normalize('NFD', w.lower()) if unicodedata.category(c) != 'Mn')
lines = []
for word, blocks in entries.items():
    body = '\x1e'.join(pos + '\x1f' + '\x1f'.join(g) for pos, g, _ in blocks[:4])
    lemmas = []
    for _, _, ls in blocks[:4]:
        lemmas += [l for l in ls if l not in lemmas and l != word]
    lines.append((key(word), word, body + '\t' + '\x1f'.join(lemmas[:2])))
lines.sort()
with open(out, 'w', encoding='utf-8', newline='\n') as f:
    for k, w, b in lines:
        f.write(f'{k}\t{w}\t{b}\n')
print(len(lines))
