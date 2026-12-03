import struct, sys, zlib
src, out = sys.argv[1], sys.argv[2]
BLOCK = 32 * 1024
lines = open(src, 'rb').read().split(b'\n')
blocks, cur, size = [], [], 0
for line in lines:
    if not line:
        continue
    cur.append(line)
    size += len(line) + 1
    if size >= BLOCK:
        blocks.append(cur); cur, size = [], 0
if cur:
    blocks.append(cur)
datas = []
for b in blocks:
    c = zlib.compressobj(9, zlib.DEFLATED, -15)
    datas.append(c.compress(b'\n'.join(b) + b'\n') + c.flush())
index = b''
for b in blocks:
    k = b[0].split(b'\t', 1)[0]
    index += struct.pack('>H', len(k)) + k
header_len = 4 + 4 + len(index) + 8 * len(blocks)
offsets, pos = b'', header_len
for d in datas:
    offsets += struct.pack('>II', pos, len(d)); pos += len(d)
with open(out, 'wb') as f:
    f.write(b'DCT1' + struct.pack('>I', len(blocks)) + index + offsets)
    for d in datas:
        f.write(d)
print(len(blocks), pos)
