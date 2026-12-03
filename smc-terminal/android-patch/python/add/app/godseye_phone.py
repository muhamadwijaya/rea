"""GOD'S EYE on the phone, without a PC: God's Eye View (Bilawal Sidhu, MIT; github.com/bilawalsidhu/gods-eye-view)
installed and run by this app itself, unmodified, the way its README runs it: the official repository archive,
`npm ci`, its setup doctor, then its Vite server (`npm run dev`) on 127.0.0.1:4173. GodsEyeHooks.java shows it full
screen (or Chrome does), as a top-level page: God's Eye View refuses to be framed by another page.

Android runs only programs that come inside an app's APK (W^X, for apps that target Android 10 and later), so the
APK carries the two programs God's Eye View needs as native libraries (lib/arm64-v8a): Node.js (libnode.so, Termux's
signed nodejs-lts build for Android, with the libraries it links as libgev_*.so; runtime.json names them, and the names
the program asks for are links to them; see node/fetch-node-android.sh) and esbuild (libesbuild.so, the official
@esbuild/android-arm64 binary of the version God's Eye View's lockfile pins). God's Eye View's esbuild package is
pointed at it with its own ESBUILD_BINARY_PATH setting. npm (JavaScript) comes from the app's assets. God's Eye View
itself and its npm packages are downloaded at install time into the app's storage (SHARX_DATA_DIR/godseye); its keys
(.env, from its POWER UP panel), caches (.gev-cache) and logs (.gev-logs) stay there across updates.

What runs differently on Android, and why:
- npm's `.bin` shims start with `#!/usr/bin/env node` and /usr/bin/env does not exist there, so the server is started
  as the program `npm run dev` starts (node node_modules/vite/bin/vite.js) and the doctor as its own script (node
  scripts/setup-doctor.mjs); its "npm on PATH" check fails on Android for the same reason and is reported as such.
- npm runs install scripts with Android's /system/bin/sh (there is no /bin/sh).
- Node.js calls Android 'android', and a package that lists the systems it supports by name (os in package.json) and
  names Linux but not Android stops `npm ci` (EBADPLATFORM). Such a package is installed with `npm ci --force` (npm
  still picks the optional packages for Android itself) only when it names Linux and this processor, and is then
  checked to carry no program for a particular system (JavaScript and WebAssembly only); otherwise the install stops.
"""

from __future__ import annotations

import atexit
import http.client
import json
import logging
import os
import re
import shutil
import signal
import subprocess
import threading
import time
import urllib.request
import zipfile
from collections import deque
from datetime import datetime, timezone
from pathlib import Path

from .errors import EngineError
from .paths import data_dir

log = logging.getLogger('sharx.godseye')

SOURCE = 'https://github.com/bilawalsidhu/gods-eye-view'
LICENSE = 'MIT'
LICENSE_URL = SOURCE + '/blob/main/LICENSE'
NOTICE = ("God's Eye View™ is a trademark of Metaversity LLC, used under license by Halfpixel, Inc. "
          "God's Eye View © 2026 Bilawal Sidhu, MIT License.")
ARCHIVE = SOURCE + '/archive/refs/heads/main.zip'
PORT = 4173
MAX_ARCHIVE = 400 << 20     # the archive is ~60 MB (source, bundled datasets, 3D models)
MAX_EXTRACTED = 1200 << 20
MAX_ENTRIES = 40_000
REQUIRED = ('package.json', 'package-lock.json', 'index.html', 'server/standalone/vite.config.js', 'LICENSE')
KEPT_LINES, SHOWN_LINES = 400, 150
ANSI = re.compile(r'\x1b\[[0-9;?]*[ -/]*[@-~]')


class Conflict(EngineError):
    status = 409
    code = 'conflict'


def _package(key: str) -> str:
    """The package name of a lockfile entry (node_modules/@scope/name)."""
    return key.rsplit('node_modules/', 1)[-1]


def _systems(entry: dict) -> str:
    parts = [', '.join(map(str, entry[field])) if isinstance(entry.get(field), list) else str(entry[field])
             for field in ('os', 'cpu', 'libc') if entry.get(field)]
    return ' / '.join(parts) or '?'


def _now() -> str:
    return datetime.now(timezone.utc).isoformat()


# ------------------------------------------------------------------ the app's programs (APK) and assets

def _native_dir() -> Path | None:
    """The APK's native library folder (Android), or SHARX_GODSEYE_RUNTIME (tests on a PC)."""
    configured = os.environ.get('SHARX_GODSEYE_RUNTIME')
    if configured:
        return Path(configured)
    try:
        from java import jclass
        value = jclass('com.sharx.invest.GodsEyeHooks').nativeLibraryDir()
        return Path(str(value)) if value else None
    except Exception as e:  # not on Android, or the app is not ready yet
        log.debug('native library dir: %s', e)
        return None


def _asset(name: str, target: Path) -> bool:
    """Copies an APK asset (godseye/…) to `target`; tests read SHARX_GODSEYE_ASSETS instead."""
    target.parent.mkdir(parents=True, exist_ok=True)
    configured = os.environ.get('SHARX_GODSEYE_ASSETS')
    if configured:
        source = Path(configured) / name
        if not source.is_file():
            return False
        shutil.copyfile(source, target)
        return True
    try:
        from java import jclass
        return bool(jclass('com.sharx.invest.GodsEyeHooks').copyAsset('godseye/' + name, str(target)))
    except Exception as e:
        log.warning('asset %s: %s', name, e)
        return False


def _listed(value: str, entries) -> bool:
    """npm's checkList (npm-install-checks): none of the '!' entries, and one of the others when there are any."""
    if isinstance(entries, str):
        entries = [entries]
    if not isinstance(entries, list):
        return True
    if entries == ['any']:
        return True
    negated, match = 0, False
    for entry in map(str, entries):
        if entry.startswith('!'):
            negated += 1
            if value == entry[1:]:
                return False
        else:
            match = match or value == entry
    return match or negated == len(entries)


def platform_mismatches(lock: dict, os_name: str, cpu: str) -> list[tuple[str, dict]]:
    """The packages `npm ci` installs as required (not optional) whose package.json leaves this system out: npm's own
    checkPlatform, which stops `npm ci` with EBADPLATFORM (optional packages of another system it skips by itself)."""
    found = []
    for key, entry in (lock.get('packages') or {}).items():
        if not key or not isinstance(entry, dict) or entry.get('optional') or entry.get('link'):
            continue
        os_ok = _listed(os_name, entry['os']) if entry.get('os') else True
        cpu_ok = _listed(cpu, entry['cpu']) if entry.get('cpu') else True
        libc_ok = not entry.get('libc') or os_name == 'linux'  # npm knows a C library only on Linux (Android: none)
        if not (os_ok and cpu_ok and libc_ok):
            found.append((key, entry))
    return found


def linux_listed(entry: dict, cpu: str) -> bool:
    """A package that names Linux (not merely by leaving it out), this processor and no C library, and does not rule
    Android out: on Android (a Linux system, which Node.js calls 'android') it is left out only by not being named."""
    systems = entry.get('os')
    systems = [systems] if isinstance(systems, str) else systems
    return isinstance(systems, list) and 'linux' in systems and '!android' not in systems \
        and (not entry.get('cpu') or _listed(cpu, entry['cpu'])) and not entry.get('libc')


NATIVE_SUFFIXES = ('.node', '.so', '.dylib', '.dll', '.exe')
NATIVE_MAGIC = (b'\x7fELF', b'\xcf\xfa\xed\xfe', b'\xce\xfa\xed\xfe', b'\xfe\xed\xfa\xcf', b'\xfe\xed\xfa\xce', b'\xca\xfe\xba\xbe')


def native_files(folder: Path) -> list[str]:
    """Programs for a particular system in an installed package (not its own node_modules): Node addons, shared
    libraries, executables (ELF, Mach-O) and node-gyp builds. None of them runs on Android unless built for it."""
    found = []
    for path in sorted(folder.rglob('*')):
        relative = path.relative_to(folder)
        if 'node_modules' in relative.parts or not path.is_file() or path.is_symlink():
            continue
        if path.suffix.lower() in NATIVE_SUFFIXES or path.name == 'binding.gyp':
            found.append(str(relative))
            continue
        try:
            with open(path, 'rb') as f:
                if f.read(4) in NATIVE_MAGIC:
                    found.append(str(relative))
        except OSError:
            found.append(str(relative))  # unreadable: not shown to be free of programs
    return found


def classify(version: str) -> tuple[str, str]:
    """The verdict of God's Eye View's setup doctor (scripts/setup-doctor.mjs, classifyNodeVersion)."""
    try:
        major, minor = (int(x) for x in version.split('.')[:2])
    except ValueError:
        return 'error', 'versi Node.js tidak terbaca'
    if major == 24 and minor >= 14:
        return 'ok', "LTS yang didukung God's Eye View"
    if major == 26:
        return 'ok', "versi yang didukung God's Eye View"
    if major == 25:
        return 'warn', 'bisa dipakai, tetapi Node 25 sudah habis masa dukungannya'
    if major < 24 or major == 24:
        return 'error', "terlalu lama: God's Eye View butuh Node 24.14 atau lebih baru"
    return 'warn', "lebih baru dari yang diuji God's Eye View (yang diuji: Node 24.22.x atau 26.x)"


class Service:
    def __init__(self, root: Path | None = None):
        self.root = root or data_dir() / 'godseye'
        self.app = self.root / 'app'
        self.lock = threading.Lock()
        self.lines: deque[tuple[int, str]] = deque(maxlen=KEPT_LINES)
        self.seq = 0
        self.job: dict | None = None
        self.job_thread: threading.Thread | None = None
        self.cancel_flag = threading.Event()
        self.tool: subprocess.Popen | None = None      # the install step running now
        self.proc: subprocess.Popen | None = None      # the server
        self.proc_state = dict(state='stopped', pid=None, started=None, exitCode=None, exited=None, lan=False)
        self.server: dict | None = None
        self.runtime_cache: tuple | None = None   # (program, (version, os, cpu), error) of the APK's Node.js
        self.runtime_info: dict = {}               # runtime.json of the APK
        self.log_file = self.root.parent / 'logs' / 'godseye.log'

    # ------------------------------------------------------------------ log

    def line(self, text: str | None) -> None:
        if text is None:
            return
        text = text.rstrip('\r\n')
        if '\r' in text:
            text = text.rsplit('\r', 1)[-1]
        clean = ''.join(ch for ch in ANSI.sub('', text) if ch == '\t' or ch >= ' ').rstrip()
        if not clean:
            return
        if len(clean) > 500:
            clean = clean[:500] + ' …'
        with self.lock:
            self.seq += 1
            self.lines.append((self.seq, clean))
        try:
            self.log_file.parent.mkdir(parents=True, exist_ok=True)
            with open(self.log_file, 'a', encoding='utf-8') as f:
                f.write(f'{datetime.now():%Y-%m-%d %H:%M:%S} {clean}\n')
        except OSError:
            pass

    # ------------------------------------------------------------------ runtime (Node.js, esbuild, npm)

    def runtime(self, fresh: bool = False) -> dict:
        """What the APK carries: Node.js and esbuild in its native library folder, npm and runtime.json (their versions)
        in its assets. runtime.json is read every time; Node.js is asked for its version again only when its program
        changed (an app update) or when `fresh`."""
        out = dict(ok=False, node=None, esbuild=None, npm=None, level='missing', summary='', detail=None, nodePath=None,
                   os=None, cpu=None)
        info: dict = {}
        # a file of this call's own: the status and the install thread read it at the same time
        target = self.root / f'.runtime-{threading.get_ident()}-{time.monotonic_ns()}.json'
        try:
            if _asset('runtime.json', target):
                info = json.loads(target.read_text(encoding='utf-8'))
        except (OSError, ValueError):
            info = {}
        finally:
            target.unlink(missing_ok=True)
        self.runtime_info = info
        out.update(esbuild=info.get('esbuild'), npm=info.get('npm'))
        native = _native_dir()
        node = native / 'libnode.so' if native else None
        if not info or node is None or not node.is_file():
            out['detail'] = ("APK ini tidak membawa Node.js untuk prosesor HP ini, jadi God's Eye View tidak bisa "
                             "berjalan di HP ini. GOD'S EYE di HP butuh HP ARM64 (arm64-v8a).")
            out['summary'] = 'Node.js bawaan aplikasi tidak ada'
            return out
        out['nodePath'] = str(node)
        key = (str(node), node.stat().st_mtime_ns)
        cached = self.runtime_cache
        if fresh or cached is None or cached[0] != key:
            facts, error = ('', '', ''), None
            try:  # the system and processor npm checks packages against: process.platform, process.arch
                done = subprocess.run([str(node), '-e', "process.stdout.write([process.versions.node, process.platform, "
                                       "process.arch].join(' '))"], capture_output=True, text=True, timeout=60, env=self.env())
                words = done.stdout.split() if done.returncode == 0 else []
                if len(words) == 3:
                    facts = tuple(words)
                else:
                    error = (done.stderr or done.stdout or '').strip()[:200] or f'exit {done.returncode}'
            except (OSError, subprocess.SubprocessError) as e:
                error = str(e)
            cached = self.runtime_cache = (key, facts, error)
        (version, os_name, cpu), error = cached[1], cached[2]
        out.update(os=os_name or None, cpu=cpu or None)
        if not version:
            out['summary'] = 'Node.js bawaan aplikasi tidak bisa dijalankan'
            out['detail'] = f'Node.js bawaan aplikasi tidak bisa dijalankan: {error}'
            return out
        level, summary = classify(version)
        if not (native / 'libesbuild.so').is_file():
            out.update(node=version, level='error', summary='esbuild bawaan aplikasi tidak ada')
        else:
            out.update(ok=level != 'error', node=version, level=level, summary=summary)
        return out

    def env(self) -> dict:
        """The environment of Node.js and npm: the app's own folders, its programs, npm's shell on Android."""
        native = _native_dir()
        env = dict(os.environ)
        home, tmp, binary = self.root / 'home', self.root / 'tmp', self.root / 'bin'
        for d in (home, tmp, binary):
            d.mkdir(parents=True, exist_ok=True)
        env.update(HOME=str(home), TMPDIR=str(tmp), npm_config_cache=str(self.root / 'npm-cache'),
                   npm_config_update_notifier='false', npm_config_fund='false', npm_config_audit='false',
                   PUPPETEER_SKIP_DOWNLOAD='1', PUPPETEER_SKIP_CHROMIUM_DOWNLOAD='1')
        env['PATH'] = str(binary) + os.pathsep + env.get('PATH', '/system/bin')
        if not Path('/bin/sh').exists() and Path('/system/bin/sh').exists():
            env['npm_config_script_shell'] = '/system/bin/sh'  # npm's default /bin/sh does not exist on Android
        # Node's own list of certificate authorities (the app has no OpenSSL certificate folder of its own)
        env['NODE_OPTIONS'] = '--use-bundled-ca'
        libs = self.runtime_info.get('libs') if isinstance(self.runtime_info.get('libs'), dict) else {}
        if native and libs:
            # the libraries Node.js needs come in the APK under lib*.so names (Android installs only those); the names the
            # program asks for (libssl.so.3, …) are links to them, found through LD_LIBRARY_PATH
            libdir = self.root / 'lib'
            libdir.mkdir(parents=True, exist_ok=True)
            for soname, apk_name in libs.items():
                if not (re.fullmatch(r'lib[\w+.-]+\.so(\.\d+)*', soname) and re.fullmatch(r'lib[\w+-]+\.so', apk_name)):
                    continue
                link, target = libdir / soname, native / apk_name
                try:
                    if link.is_symlink() and os.readlink(link) != str(target):
                        link.unlink()
                    if not link.is_symlink():
                        link.symlink_to(target)
                except OSError as e:
                    log.warning('library link %s: %s', soname, e)
            env['LD_LIBRARY_PATH'] = str(libdir)
        if native:
            env['ESBUILD_BINARY_PATH'] = str(native / 'libesbuild.so')  # esbuild's own setting for a given binary
            node = native / 'libnode.so'
            link = binary / 'node'
            try:  # npm scripts call `node` by name: a link to the APK's own program (the APK folder moves on updates)
                if link.is_symlink() or link.exists():
                    if os.readlink(link) != str(node):
                        link.unlink()
                if not link.exists():
                    link.symlink_to(node)
            except OSError as e:
                log.warning('node link: %s', e)
        return env

    def ensure_npm(self, runtime: dict) -> Path:
        npm = self.root / 'npm'
        stamp = npm / '.sharx-version'
        if stamp.is_file() and stamp.read_text(encoding='utf-8').strip() == str(runtime.get('npm')):
            return npm / 'bin' / 'npm-cli.js'
        archive = self.root / 'npm.zip'
        if not _asset('npm.zip', archive):
            raise Conflict('npm bawaan aplikasi tidak ada di APK ini.')
        if npm.exists():
            shutil.rmtree(npm)
        npm.mkdir(parents=True)
        root = npm.resolve()
        with zipfile.ZipFile(archive) as z:
            for item in z.infolist():
                target = (npm / item.filename).resolve()
                if not target.is_relative_to(root):
                    raise Conflict('Arsip npm aplikasi tidak valid.')
            z.extractall(npm)
        archive.unlink(missing_ok=True)
        stamp.write_text(str(runtime.get('npm')), encoding='utf-8')
        cli = npm / 'bin' / 'npm-cli.js'
        if not cli.is_file():
            raise Conflict('npm bawaan aplikasi tidak lengkap.')
        self.line(f"npm {runtime.get('npm')} (bawaan aplikasi) disiapkan.")
        return cli

    # ------------------------------------------------------------------ status

    def manifest(self) -> dict | None:
        try:
            return json.loads((self.root / 'installed.json').read_text(encoding='utf-8'))
        except (OSError, ValueError):
            return None

    def write_manifest(self, data: dict) -> None:
        self.root.mkdir(parents=True, exist_ok=True)
        tmp = self.root / 'installed.json.tmp'
        tmp.write_text(json.dumps(data, indent=1), encoding='utf-8')
        os.replace(tmp, self.root / 'installed.json')

    def installed(self, manifest: dict | None) -> bool:
        return bool(manifest and manifest.get('setupOk') and (self.app / 'package.json').is_file()
                    and (self.app / 'node_modules' / 'vite' / 'package.json').is_file())

    def status(self, after: int = 0) -> dict:
        server = self.probe()
        runtime = self.runtime()
        manifest = self.manifest()
        with self.lock:
            lines = [t for s, t in self.lines if s > after][-SHOWN_LINES:]
            view = None if not manifest else {k: manifest.get(k) for k in ('commit', 'version', 'installedAt', 'nodeVersion', 'setupOk')}
            node = dict(level=runtime['level'], version=runtime['node'], path=runtime['nodePath'],
                        summary=(f"{runtime['summary']} (bawaan aplikasi)" if runtime['node'] else runtime['summary']),
                        advisory=runtime['detail'])
            return dict(mode='phone', source=SOURCE, license=LICENSE, licenseUrl=LICENSE_URL, notice=NOTICE,
                        folder=str(self.app), port=PORT, installed=self.installed(manifest), install=view, node=node,
                        runtime=dict(ok=runtime['ok'], node=runtime['node'], esbuild=runtime['esbuild'], npm=runtime['npm']),
                        job=self.job, process=dict(self.proc_state), server=server, lan=False, logSeq=self.seq, log=lines)

    def probe(self, fresh: bool = False) -> dict:
        cached = self.server
        if not fresh and cached and time.monotonic() - cached['_at'] < 1.5:
            return {k: v for k, v in cached.items() if k != '_at'}
        state, detail = 'offline', None
        try:
            conn = http.client.HTTPConnection('127.0.0.1', PORT, timeout=5)
            conn.request('GET', '/')
            response = conn.getresponse()
            body = response.read(65536).decode('utf-8', 'replace')
            conn.close()
            if response.status == 200 and "<title>God's Eye View</title>" in body:
                state = 'online'
            else:
                state, detail = 'other', f"Port {PORT} menjawab HTTP {response.status}, bukan God's Eye View."
        except (OSError, http.client.HTTPException) as e:
            if 'timed out' in str(e):
                detail = 'Server tidak menjawab dalam 5 detik.'
        result = dict(state=state, url=f'http://127.0.0.1:{PORT}/' if state == 'online' else None, lanUrl=None,
                      detail=detail, checked=_now(), _at=time.monotonic())
        self.server = result
        return {k: v for k, v in result.items() if k != '_at'}

    # ------------------------------------------------------------------ install

    def begin_install(self) -> dict:
        server = self.probe(fresh=True)
        with self.lock:
            if self.job_thread and self.job_thread.is_alive():
                raise Conflict("Pemasangan God's Eye View sedang berjalan.")
            if self.proc is not None:
                raise Conflict("Hentikan God's Eye View dulu, lalu pasang ulang / perbarui.")
            if server['state'] == 'online':
                raise Conflict(f"God's Eye View lain sedang berjalan di port {PORT}. Tutup dulu.")
            self.cancel_flag.clear()
            self.job = dict(state='running', step='runtime', started=_now(), finished=None, error=None)
            self.job_thread = threading.Thread(target=self.install, name='godseye-install', daemon=True)
            self.job_thread.start()
        return dict(ok=True, message="Pemasangan God's Eye View dimulai.")

    def cancel(self) -> dict:
        with self.lock:
            if not (self.job_thread and self.job_thread.is_alive()):
                raise Conflict('Tidak ada pemasangan yang berjalan.')
            self.cancel_flag.set()
            tool = self.tool
        if tool is not None:
            self.kill(tool)
        return dict(ok=True, message='Pemasangan dibatalkan.')

    def step(self, step: str, text: str) -> None:
        with self.lock:
            if self.job:
                self.job = dict(self.job, step=step)
        self.line(f'▶ {text}')

    def finish(self, state: str, error: str | None) -> None:
        with self.lock:
            if self.job:
                self.job = dict(self.job, state=state, finished=_now(), error=error)
        self.line("✔ God's Eye View terpasang di HP ini. Tekan JALANKAN." if state == 'done' else f'✖ {error}')

    def check_cancel(self) -> None:
        if self.cancel_flag.is_set():
            raise InterruptedError

    def install(self) -> None:
        try:
            self.root.mkdir(parents=True, exist_ok=True)
            self.step('runtime', 'Memeriksa Node.js, esbuild dan npm bawaan aplikasi …')
            runtime = self.runtime(fresh=True)
            if not runtime['node']:
                raise Conflict(runtime['detail'] or runtime['summary'])
            if not runtime['ok']:
                raise Conflict(f"Node.js {runtime['node']} bawaan aplikasi: {runtime['summary']}.")
            self.line(f"Node.js {runtime['node']} — {runtime['summary']} · esbuild {runtime['esbuild']} · npm {runtime['npm']}")
            cli = self.ensure_npm(runtime)

            url = os.environ.get('SHARX_GODSEYE_ARCHIVE') or ARCHIVE
            self.step('download', f"Mengunduh God's Eye View dari {url} …")
            archive = self.root / 'download.zip'
            try:
                self.download(url, archive)
                self.check_cancel()

                self.step('extract', 'Membuka arsip …')
                prefix, names, forced = self.read_archive(archive, runtime)
                commit, files, version = self.extract(archive, prefix, names)
            finally:  # ±60 MB of the app's storage: also when the archive is refused or the install is canceled
                archive.unlink(missing_ok=True)
            self.line(f"{len(files)} file God's Eye View {version or ''}{f' (commit {commit[:7]})' if commit else ''} di {self.app}")
            base = dict(commit=commit, version=version, installedAt=_now(), nodeVersion=runtime['node'], archive=url, files=files)
            self.write_manifest(dict(base, setupOk=False))

            self.step('deps', "npm ci: memasang dependensi persis sesuai package-lock.json God's Eye View (beberapa menit; "
                              '±100 MB diunduh, ±600 MB di penyimpanan bersama cache npm) …')
            for key, entry in forced:
                self.line(f"  {_package(key)} {entry.get('version') or ''}: package.json-nya hanya menyebut {_systems(entry)} — "
                          f"Linux disebut, Android (Linux juga; Node.js menamainya '{runtime['os']}') tidak. npm ci memakai "
                          '--force agar paket wajib ini tetap dipasang; paket opsional tetap dipilih npm untuk HP ini.')
            code = self.run_tool([runtime['nodePath'], str(cli), 'ci', '--no-audit', '--no-fund'] + (['--force'] if forced else []))
            if code != 0:
                raise Conflict(f'npm ci gagal (exit {code}). Lihat log; periksa koneksi internet lalu tekan PASANG lagi.')
            for key, entry in forced:
                folder = self.app / key
                programs = native_files(folder) if folder.is_dir() else ['(tidak terpasang)']
                if programs:
                    raise Conflict(f"{_package(key)} {entry.get('version') or ''} membawa program untuk sistem lain "
                                   f"({programs[0]}); program itu tidak berjalan di Android, jadi God's Eye View versi ini "
                                   'tidak bisa dijalankan di HP ini.')
                self.line(f'  {_package(key)}: isinya JavaScript/WebAssembly saja (tanpa program untuk sistem tertentu), '
                          'jadi berjalan di HP ini.')

            self.step('doctor', "Pemeriksaan resmi God's Eye View (scripts/setup-doctor.mjs, yang dijalankan npm run doctor) …")
            self.run_tool([runtime['nodePath'], 'scripts/setup-doctor.mjs'])
            report = self.doctor_json(runtime['nodePath'])
            ready = report is not None and report.get('node', {}).get('level') != 'error' and report.get('dependenciesInstalled')
            if report is not None and not (report.get('npm') or {}).get('available'):
                self.line("  Catatan: pemeriksaan \"npm di PATH\" memang gagal di Android (perintah npm tidak bisa dipasang di "
                          'penyimpanan aplikasi); SHARX menjalankan npm lewat Node.js bawaan aplikasi.')
            if not ready:
                raise Conflict("Pemeriksaan God's Eye View melaporkan belum siap (Node.js atau dependensi; lihat log).")
            self.write_manifest(dict(base, setupOk=True))
            self.finish('done', None)
        except InterruptedError:
            self.finish('canceled', 'Pemasangan dibatalkan.')
        except EngineError as e:
            self.finish('failed', e.message)
        except (OSError, ValueError, zipfile.BadZipFile, subprocess.SubprocessError) as e:
            log.warning('God\'s Eye View install failed: %s', e)
            self.finish('failed', f'Pemasangan gagal: {e}')

    def download(self, url: str, target: Path) -> None:
        request = urllib.request.Request(url, headers={'User-Agent': 'SHARX-INVEST'})
        done, report = 0, 4 << 20
        part = target.with_suffix('.part')
        try:
            with urllib.request.urlopen(request, timeout=60) as response, open(part, 'wb') as f:
                size = (response.headers.get('Content-Length') or '').strip()
                expected = int(size) if size.isdigit() else None
                if expected is not None and expected > MAX_ARCHIVE:
                    raise Conflict(f"Arsip God's Eye View lebih besar dari {MAX_ARCHIVE >> 20} MB; unduhan dihentikan.")
                while True:
                    self.check_cancel()
                    chunk = response.read(1 << 16)
                    if not chunk:
                        break
                    done += len(chunk)
                    if done > MAX_ARCHIVE:
                        raise Conflict(f"Arsip God's Eye View lebih besar dari {MAX_ARCHIVE >> 20} MB; unduhan dihentikan.")
                    f.write(chunk)
                    if done >= report:
                        self.line(f'  {done / 1048576:.1f} MB')
                        report += 4 << 20
            # http.client ends a body cut short without an error when the server named its length
            if expected is not None and done != expected:
                raise Conflict(f"Unduhan God's Eye View terputus ({done // 1024} dari {expected // 1024} KB). Periksa koneksi "
                               'internet lalu tekan PASANG lagi.')
            os.replace(part, target)
        finally:  # a broken or canceled download leaves nothing behind
            part.unlink(missing_ok=True)
        self.line(f'Terunduh {done / 1024:.0f} KB.')

    def read_archive(self, archive: Path, runtime: dict) -> tuple[str, list[zipfile.ZipInfo], list[tuple[str, dict]]]:
        """Checks the archive before anything of the current install is replaced: one project folder, God's Eye View,
        the esbuild version its lockfile pins is the one the APK carries, and every package npm ci must install names
        this system or at least Linux. Returns the packages that name Linux but not Android (npm ci --force)."""
        with zipfile.ZipFile(archive) as z:
            names = z.infolist()
            if not names or len(names) > MAX_ENTRIES:
                raise Conflict("Arsip God's Eye View tidak valid.")
            first = names[0].filename
            if '/' not in first or first.startswith('/'):
                raise Conflict("Arsip God's Eye View tidak berisi folder proyek.")
            prefix = first.split('/', 1)[0] + '/'
            try:
                package = json.loads(z.read(prefix + 'package.json'))
                lock = json.loads(z.read(prefix + 'package-lock.json'))
            except (KeyError, ValueError):
                raise Conflict("Arsip ini bukan God's Eye View (package.json / package-lock.json tidak ada).")
            if package.get('name') != 'gods-eye-view':
                raise Conflict("Arsip ini bukan God's Eye View (nama paket bukan gods-eye-view).")
            pinned = ((lock.get('packages') or {}).get('node_modules/esbuild') or {}).get('version')
            if pinned and runtime.get('esbuild') and pinned != runtime['esbuild']:
                raise Conflict(f"God's Eye View versi ini memakai esbuild {pinned}, sedangkan aplikasi SHARX ini membawa esbuild "
                               f"{runtime['esbuild']}. Android hanya menjalankan program yang ada di dalam APK, jadi versi ini "
                               'butuh APK SHARX yang lebih baru. Pemasangan yang ada tidak diubah.')
            os_name, cpu = runtime.get('os') or '', runtime.get('cpu') or ''
            mismatched = platform_mismatches(lock, os_name, cpu)
            blocked = [(key, entry) for key, entry in mismatched if not linux_listed(entry, cpu)]
            if blocked:
                key, entry = blocked[0]
                raise Conflict(f"God's Eye View versi ini butuh paket {_package(key)} {entry.get('version') or ''}, yang menurut "
                               f"package.json-nya hanya untuk {_systems(entry)}; paket itu tidak bisa dipasang di HP ini "
                               f'({os_name}/{cpu}). Pemasangan yang ada tidak diubah.')
        return prefix, names, mismatched

    def extract(self, archive: Path, prefix: str, names: list[zipfile.ZipInfo]) -> tuple[str | None, list[str], str | None]:
        staging = self.root / 'app.new'
        if staging.exists():
            shutil.rmtree(staging)
        staging.mkdir(parents=True)
        try:
            stage_root = staging.resolve()
            files: list[str] = []
            total = 0
            with zipfile.ZipFile(archive) as z:
                for item in names:
                    self.check_cancel()
                    if not item.filename.startswith(prefix):
                        raise Conflict("Arsip God's Eye View berisi file di luar folder proyek.")
                    relative = item.filename[len(prefix):]
                    if not relative or relative.endswith('/'):
                        continue
                    target = (staging / relative).resolve()
                    if '\0' in relative or relative.startswith('/') or ':' in relative or not target.is_relative_to(stage_root):
                        raise Conflict(f"Arsip God's Eye View berisi path tidak aman: {relative}")
                    total += item.file_size
                    if total > MAX_EXTRACTED:
                        raise Conflict("Isi arsip God's Eye View terlalu besar.")
                    target.parent.mkdir(parents=True, exist_ok=True)
                    with z.open(item) as src, open(target, 'wb') as dst:
                        shutil.copyfileobj(src, dst, 1 << 16)
                    files.append(relative)
                comment = z.comment.decode('ascii', 'replace').strip()
            missing = [name for name in REQUIRED if name not in files]
            if missing:
                raise Conflict(f"Arsip ini bukan God's Eye View ({missing[0]} tidak ada).")
            previous = set((self.manifest() or {}).get('files') or [])
            app_root = self.app
            app_root.mkdir(parents=True, exist_ok=True)
            for relative in files:
                target = app_root / relative
                target.parent.mkdir(parents=True, exist_ok=True)
                os.replace(staging / relative, target)
            current = set(files)
            for stale in sorted(previous - current):
                path = (app_root / stale).resolve()
                if path.is_relative_to(app_root.resolve()) and path.is_file():
                    path.unlink()
                    self.line(f"  dihapus (tidak ada lagi di God's Eye View): {stale}")
        finally:  # the unpacked copy: also when the archive is refused halfway or the install is canceled
            shutil.rmtree(staging, ignore_errors=True)
        try:
            version = json.loads((app_root / 'package.json').read_text(encoding='utf-8')).get('version')
        except (OSError, ValueError):
            version = None
        commit = comment.lower() if len(comment) == 40 and all(c in '0123456789abcdefABCDEF' for c in comment) else None
        return commit, files, version

    def run_tool(self, args: list[str]) -> int:
        process = subprocess.Popen(args, cwd=self.app, env=self.env(), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   stdin=subprocess.DEVNULL, text=True, encoding='utf-8', errors='replace',
                                   start_new_session=True)
        with self.lock:
            self.tool = process
        try:
            for raw in process.stdout:
                self.line(raw)
            code = process.wait()
        finally:
            with self.lock:
                self.tool = None
        self.check_cancel()
        return code

    def doctor_json(self, node: str) -> dict | None:
        try:
            done = subprocess.run([node, 'scripts/setup-doctor.mjs', '--json'], cwd=self.app, env=self.env(), capture_output=True,
                                  text=True, timeout=120)
            return json.loads(done.stdout)
        except (OSError, subprocess.SubprocessError, ValueError):
            return None

    # ------------------------------------------------------------------ run

    def start(self) -> dict:
        server = self.probe(fresh=True)
        runtime = self.runtime(fresh=True)
        with self.lock:
            if self.job_thread and self.job_thread.is_alive():
                raise Conflict("Tunggu pemasangan God's Eye View selesai.")
            if self.proc is not None:
                raise Conflict("God's Eye View sudah berjalan.")
        if not self.installed(self.manifest()):
            raise Conflict("God's Eye View belum terpasang. Tekan PASANG dulu.")
        if not runtime['ok']:
            raise Conflict(runtime['detail'] or runtime['summary'])
        try:
            installed_esbuild = json.loads((self.app / 'node_modules' / 'esbuild' / 'package.json').read_text(encoding='utf-8')).get('version')
        except (OSError, ValueError):
            installed_esbuild = None
        if installed_esbuild and runtime['esbuild'] and installed_esbuild != runtime['esbuild']:
            raise Conflict(f"God's Eye View terpasang memakai esbuild {installed_esbuild}, aplikasi ini membawa esbuild "
                           f"{runtime['esbuild']}. Tekan PERBARUI.")
        if server['state'] == 'online':
            raise Conflict(f"God's Eye View sudah berjalan di port {PORT}; tekan BUKA.")
        if server['state'] == 'other':
            raise Conflict(f'Port {PORT} dipakai program lain di HP ini.')
        # what `npm run dev -- --host 127.0.0.1 --port 4173 --strictPort` starts (npm's .bin shim cannot run on Android)
        args = [runtime['nodePath'], 'node_modules/vite/bin/vite.js', '--host', '127.0.0.1', '--port', str(PORT), '--strictPort']
        process = subprocess.Popen(args, cwd=self.app, env=self.env(), stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                                   stdin=subprocess.DEVNULL, text=True, encoding='utf-8', errors='replace', start_new_session=True)
        with self.lock:
            self.proc = process
            self.proc_state = dict(state='running', pid=process.pid, started=_now(), exitCode=None, exited=None, lan=False)
            self.server = None
        self.line(f"--- God's Eye View dijalankan di HP ini (pid {process.pid}, vite = npm run dev) ---")
        threading.Thread(target=self.pump, args=(process,), name='godseye-server', daemon=True).start()
        return dict(ok=True, message="God's Eye View dijalankan di HP ini. Pemuatan pertama bisa sampai satu-dua menit.")

    def pump(self, process: subprocess.Popen) -> None:
        for raw in process.stdout:
            self.line(raw)
        code = process.wait()
        with self.lock:
            if self.proc is not process:
                return
            self.proc = None
            self.proc_state = dict(self.proc_state, state='exited', pid=None, exitCode=code, exited=_now())
            self.server = None
        self.line(f"--- God's Eye View berhenti (exit {code}) ---")

    def kill(self, process: subprocess.Popen, grace: float = 4.0) -> None:
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except (OSError, ProcessLookupError):
            pass
        try:
            process.wait(timeout=grace)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except (OSError, ProcessLookupError):
                pass
            try:
                process.wait(timeout=3)
            except subprocess.TimeoutExpired:
                pass

    def stop(self) -> dict:
        with self.lock:
            process = self.proc
            if process is None:
                raise Conflict("God's Eye View tidak sedang berjalan.")
            self.proc_state = dict(self.proc_state, state='stopping')
        self.line("--- menutup God's Eye View ---")
        self.kill(process)
        with self.lock:
            self.server = None
        return dict(ok=True, message="God's Eye View ditutup.")

    def shutdown(self) -> None:
        with self.lock:
            processes = [p for p in (self.proc, self.tool) if p is not None]
        self.cancel_flag.set()
        for p in processes:
            self.kill(p, grace=2.0)


_service: Service | None = None
_service_lock = threading.Lock()


def service() -> Service:
    global _service
    with _service_lock:
        if _service is None:
            _service = Service()
            atexit.register(_service.shutdown)
        return _service


def dispatch(method: str, p: str, q: dict, b: dict):
    s = service()
    post = method == 'POST'
    if p == '/godseye/status':
        try:
            after = int(q.get('after') or 0)
        except ValueError:
            after = 0
        return s.status(after)
    if not post:
        raise Conflict('Aksi GOD\'S EYE harus POST.')
    if p == '/godseye/install':
        return s.begin_install()
    if p == '/godseye/cancel':
        return s.cancel()
    if p == '/godseye/start':
        return s.start()
    if p == '/godseye/stop':
        return s.stop()
    raise Conflict('Aksi GOD\'S EYE tidak dikenal.')
