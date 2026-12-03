"""Takes Node.js and the libraries it links out of Termux's extracted packages into the output folder that build.sh
reads (NODE_ANDROID): libnode.so, libgev_<name>.so, runtime-libs.json, version and licenses/. Checks what Android
needs of them: AArch64, Android's program loader (/system/bin/linker64), 16 KB page alignment, and a Node.js version
God's Eye View supports. Run with python3 -I: the files are downloaded data.

    python3 -I termux_collect.py <…/data/data/com.termux/files/usr> <output folder> <plan of fetch-node-android.sh> \
        [<package>=<license file> …]

A package=file pair gives the license text of a package whose Termux package carries none usable.
"""
import json
import re
import shutil
import subprocess
import sys
from pathlib import Path

ANDROID = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so'}  # Android's own libraries
PAGE = 0x4000  # 16 KB pages (Android 15 and later devices)


def fail(message: str) -> None:
    sys.exit(f'termux collect: {message}')


def elf(path: Path) -> dict:
    text = subprocess.run(['readelf', '-hlWd', str(path)], capture_output=True, text=True, check=True).stdout
    interp = re.search(r'\[Requesting program interpreter: (.*?)\]', text)
    soname = re.search(r'\(SONAME\)\s+Library soname: \[(.*?)\]', text)
    return dict(machine=(re.search(r'Machine:\s+(.*)', text) or [None, ''])[1].strip(),
                interp=interp.group(1) if interp else None,
                needed=re.findall(r'\(NEEDED\)\s+Shared library: \[(.*?)\]', text),
                soname=soname.group(1) if soname else None,
                aligns=[int(a, 16) for a in re.findall(r'^\s+LOAD\s+.*\s(0x[0-9a-f]+)$', text, re.M)])


def check(name: str, facts: dict) -> None:
    if facts['machine'] != 'AArch64':
        fail(f'{name}: {facts["machine"]}, not AArch64')
    if not facts['aligns'] or min(facts['aligns']) < PAGE:
        fail(f'{name}: not aligned for 16 KB pages')


def license_text(prefix: Path, package: str) -> str | None:
    """The package's license as Termux ships it (share/doc/<package>/copyright or LICENSE, often a link into
    termux-licenses' share/LICENSES)."""
    for name in ('copyright', 'LICENSE'):
        path = prefix / 'share' / 'doc' / package / name
        if path.is_symlink() or path.exists():
            target = path.resolve()
            if not target.is_relative_to(prefix.resolve()) or not target.is_file():
                return None
            text = target.read_text(encoding='utf-8', errors='replace')
            return text if len(text) > 200 and not text.startswith('404') else None
    return None


def node_section(node_license: str, title: str) -> str | None:
    """A section of Node.js's LICENSE ("- ICU, located at …, is licensed as follows: …")."""
    match = re.search(rf'^- {re.escape(title)}, located at .*?(?=^- |\Z)', node_license, re.M | re.S)
    return match.group(0) if match else None


def main() -> None:
    prefix, out, plan = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    given = dict(pair.split('=', 1) for pair in sys.argv[4:])
    packages = dict(line.split()[:2] for line in plan.read_text().splitlines() if line.strip())

    node = prefix / 'bin' / 'node'
    facts = elf(node)
    check('node', facts)
    if facts['interp'] != '/system/bin/linker64':
        fail(f'node: program loader {facts["interp"]}, not Android\'s /system/bin/linker64')
    header = (prefix / 'include' / 'node' / 'node_version.h').read_text()
    version = '.'.join(re.search(rf'#define NODE_{part}_VERSION (\d+)', header).group(1) for part in ('MAJOR', 'MINOR', 'PATCH'))
    major, minor = (int(x) for x in version.split('.')[:2])
    if not ((major == 24 and minor >= 14) or major == 26):
        fail(f"Node.js {version}: God's Eye View needs 24.14 or later in 24.x, or 26.x")
    if not packages.get('nodejs-lts', '').split('-')[0].endswith(version):
        fail(f'Node.js {version} is not the pinned nodejs-lts {packages.get("nodejs-lts")}')
    shutil.copyfile(node, out / 'libnode.so')

    libs: dict[str, str] = {}
    queue = list(facts['needed'])
    while queue:
        soname = queue.pop(0)
        if soname in ANDROID or soname in libs:
            continue
        path = prefix / 'lib' / soname
        real = path.resolve()
        if not real.is_file() or not real.is_relative_to(prefix.resolve()):
            fail(f'{soname}: not in the packages')
        lib = elf(real)
        check(soname, lib)
        short = soname[3:].split('.so')[0] if soname.startswith('lib') else ''
        short = {'c++_shared': 'cxx'}.get(short, short)
        if not re.fullmatch(r'[a-z0-9_]+', short):
            fail(f'{soname}: no APK name for it')
        libs[soname] = f'libgev_{short}.so'
        shutil.copyfile(real, out / libs[soname])
        queue.extend(lib['needed'])
    (out / 'runtime-libs.json').write_text(json.dumps(dict(sorted(libs.items())), indent=1) + '\n')
    (out / 'version').write_text(version + '\n')

    licenses = out / 'licenses'
    licenses.mkdir(exist_ok=True)
    node_license = license_text(prefix, 'nodejs-lts')
    if not node_license:
        fail('no Node.js license text')
    (licenses / 'node-LICENSE.txt').write_text(node_license)
    for package in sorted(packages):
        if package in ('nodejs-lts', 'termux-licenses'):
            continue
        text = Path(given[package]).read_text(encoding='utf-8') if package in given else license_text(prefix, package)
        if text is None and package == 'libicu':  # Termux's libicu carries no license text; Node.js quotes ICU's
            section = node_section(node_license, 'ICU')
            text = section and ("ICU's license as Node.js's LICENSE quotes it (Termux's libicu package carries no "
                                'license text of its own).\n\n' + section)
        if not text:
            fail(f'{package}: no license text')
        (licenses / f'{package}-LICENSE.txt').write_text(text)
    print(f'Node.js {version}: ' + ', '.join(f'{k} → {v}' for k, v in libs.items()))


if __name__ == '__main__':
    main()
