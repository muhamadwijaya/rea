"""Adds <uses-permission> entries to the compiled AndroidManifest.xml that apktool leaves binary (decoded with -r).

The new element is a copy of the manifest's last <uses-permission>, naming the new permission; its name is appended to
the string pool, so every existing string index stays as it was. Permissions the manifest already names are left alone.

    python3 manifest_patch.py path/to/AndroidManifest.xml android.permission.MODIFY_AUDIO_SETTINGS

MODIFY_AUDIO_SETTINGS (a normal permission, granted at install without a prompt): Android's WebView refuses to open the
microphone for a page without it (Chromium's AudioManagerAndroid.setCommunicationDevice: "Requires
MODIFY_AUDIO_SETTINGS and RECORD_AUDIO"), and getUserMedia then fails with NotReadableError. God's Eye View's GEV MIC
records in a WebView.
"""
import struct
import sys

RES_XML, STRING_POOL, RESOURCE_MAP = 0x0003, 0x0001, 0x0180
START_ELEMENT, END_ELEMENT = 0x0102, 0x0103
UTF8 = 0x100
TYPE_STRING = 0x03


def chunks(b, off, end):
    while off < end:
        kind, header, size = struct.unpack_from('<HHI', b, off)
        if size < 8 or off + size > end:
            raise ValueError(f'bad chunk at {off}')
        yield off, kind, header, size
        off += size


def length(b, off, utf8):
    """Length prefix of a pool string: (value, bytes used)."""
    if utf8:
        n = b[off]
        return ((n & 0x7F) << 8 | b[off + 1], 2) if n & 0x80 else (n, 1)
    n = struct.unpack_from('<H', b, off)[0]
    return ((n & 0x7FFF) << 16 | struct.unpack_from('<H', b, off + 2)[0], 4) if n & 0x8000 else (n, 2)


def read_pool(b, off):
    count, styles, flags, start, _ = struct.unpack_from('<IIIII', b, off + 8)
    if styles:
        raise ValueError('string pool with styles: not expected in a manifest')
    utf8 = bool(flags & UTF8)
    out = []
    for i in range(count):
        p = off + start + struct.unpack_from('<I', b, off + 28 + 4 * i)[0]
        if utf8:
            _, used = length(b, p, True)
            n, used2 = length(b, p + used, True)
            p += used + used2
            out.append(b[p:p + n].decode('utf-8'))
        else:
            n, used = length(b, p, False)
            out.append(b[p + used:p + used + 2 * n].decode('utf-16-le'))
    return out, flags


def encode(s, utf8):
    if utf8:
        data = s.encode('utf-8')
        units = len(s.encode('utf-16-le')) // 2

        def prefix(n):
            return bytes([n]) if n < 0x80 else bytes([0x80 | n >> 8, n & 0xFF])
        return prefix(units) + prefix(len(data)) + data + b'\0'
    data = s.encode('utf-16-le')
    n = len(data) // 2
    head = struct.pack('<H', n) if n < 0x8000 else struct.pack('<HH', 0x8000 | n >> 16, n & 0xFFFF)
    return head + data + b'\0\0'


def write_pool(strings, flags):
    utf8 = bool(flags & UTF8)
    offsets, data = [], b''
    for s in strings:
        offsets.append(len(data))
        data += encode(s, utf8)
    data += b'\0' * (-len(data) % 4)
    start = 28 + 4 * len(strings)
    body = struct.pack(f'<{len(offsets)}I', *offsets) + data
    return struct.pack('<HHIIIIII', STRING_POOL, 28, start + len(data), len(strings), 0, flags, start, 0) + body


def patch(b, permissions):
    kind, header, size = struct.unpack_from('<HHI', b, 0)
    if kind != RES_XML or size != len(b):
        raise ValueError('not a compiled Android XML file')
    pool_at = pool_size = None
    for off, kind, _, csize in chunks(b, header, len(b)):
        if kind == STRING_POOL:
            pool_at, pool_size = off, csize
            break
    if pool_at is None:
        raise ValueError('no string pool')
    strings, flags = read_pool(b, pool_at)
    nodes_at = pool_at + pool_size

    # the manifest's <uses-permission> elements: (start offset, end offset after its END_ELEMENT, permission name)
    uses, named, open_use = [], set(), None
    for off, kind, _, csize in chunks(b, nodes_at, len(b)):
        if kind == START_ELEMENT:
            _, _, _, name, attr_start, attr_size, count = struct.unpack_from('<IIiiHHH', b, off + 8)
            if strings[name] == 'uses-permission':
                value = None
                for i in range(count):
                    a = off + 16 + attr_start + i * attr_size
                    _, aname, raw = struct.unpack_from('<iii', b, a)
                    if strings[aname] == 'name' and raw >= 0:
                        value = strings[raw]
                open_use = (off, value)
        elif kind == END_ELEMENT and open_use is not None:
            name = struct.unpack_from('<i', b, off + 20)[0]
            if strings[name] == 'uses-permission':
                uses.append((open_use[0], off + csize, open_use[1]))
                named.add(open_use[1])
                open_use = None
    if not uses:
        raise ValueError('the manifest has no <uses-permission> to copy')
    wanted = [p for p in permissions if p not in named]
    if not wanted:
        return b, []

    start, end, _ = uses[-1]
    template = bytearray(b[start:end])
    _, _, _, name, attr_start, attr_size, count = struct.unpack_from('<IIiiHHH', template, 8)
    added = b''
    for permission in wanted:
        index = len(strings)
        strings.append(permission)
        element = bytearray(template)
        for i in range(count):
            a = 16 + attr_start + i * attr_size
            if strings[struct.unpack_from('<i', element, a + 4)[0]] == 'name':
                if element[a + 15] != TYPE_STRING:
                    raise ValueError('uses-permission name is not a string')
                struct.pack_into('<i', element, a + 8, index)
                struct.pack_into('<I', element, a + 16, index)
        added += bytes(element)
    pool = write_pool(strings, flags)
    out = b[header:pool_at] + pool + b[nodes_at:end] + added + b[end:]
    out = struct.pack('<HHI', RES_XML, header, header + len(out)) + b[8:header] + out
    return out, wanted


def main():
    path, permissions = sys.argv[1], sys.argv[2:]
    if not permissions:
        sys.exit('usage: manifest_patch.py AndroidManifest.xml PERMISSION...')
    data = open(path, 'rb').read()
    out, added = patch(data, permissions)
    if added:
        open(path, 'wb').write(out)
    print('manifest: added ' + ', '.join(added) if added else 'manifest: permissions already present')


if __name__ == '__main__':
    main()
