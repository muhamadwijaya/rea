"""Reads Termux's repository index as gpgv verified it (the signed text of InRelease) and the aarch64 package list:
checks the list's size and SHA-256 against the index, then prints `name version file sha256` for each pinned package
(name=version). Run with python3 -I: the files are downloaded data.

    python3 -I termux_index.py <verified Release> <Packages> nodejs-lts=24.22.3 libc++=30 …
"""
import hashlib
import re
import sys

LIST = 'main/binary-aarch64/Packages'


def fail(message: str) -> None:
    sys.exit(f'termux index: {message}')


def main() -> None:
    release, packages, *pins = sys.argv[1:]
    text = open(release, encoding='utf-8').read()
    section = re.search(r'^SHA256:\n((?:[ \t].*\n?)+)', text, re.M)
    expected = None
    for line in (section.group(1).splitlines() if section else []):
        parts = line.split()
        if len(parts) == 3 and parts[2] == LIST:
            expected = (parts[0].lower(), int(parts[1]))
    if not expected:
        fail(f'the signed index names no SHA-256 for {LIST}')
    data = open(packages, 'rb').read()
    if len(data) != expected[1] or hashlib.sha256(data).hexdigest() != expected[0]:
        fail(f'{LIST} does not match the signed index')

    records: dict[str, list[dict]] = {}
    for stanza in data.decode('utf-8').split('\n\n'):
        fields = {}
        for line in stanza.splitlines():
            if line[:1] in (' ', '\t') or ':' not in line:
                continue
            key, value = line.split(':', 1)
            fields[key] = value.strip()
        if 'Package' in fields:
            records.setdefault(fields['Package'], []).append(fields)

    for pin in pins:
        name, _, version = pin.partition('=')
        found = [r for r in records.get(name, []) if r.get('Version') == version]
        if not found:
            now = ', '.join(r.get('Version', '?') for r in records.get(name, [])) or 'none'
            fail(f'{name} {version} is no longer in the repository (now: {now}); check the new version and pin it')
        record = found[0]
        file, digest = record.get('Filename', ''), record.get('SHA256', '').lower()
        if record.get('Architecture') not in ('aarch64', 'all'):
            fail(f'{name}: architecture {record.get("Architecture")}')
        if not re.fullmatch(r'pool/[A-Za-z0-9._+~:/-]+\.deb', file) or '..' in file:
            fail(f'{name}: unexpected file name {file!r}')
        if not re.fullmatch(r'[0-9a-f]{64}', digest):
            fail(f'{name}: no SHA-256')
        print(name, version, file, digest)


if __name__ == '__main__':
    main()
