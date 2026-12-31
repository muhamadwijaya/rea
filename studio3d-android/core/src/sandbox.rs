//! Linux mini di folder privat aplikasi, dijalankan lewat PRoot tanpa root. Tempat Claude Code, Blender, dan SolidCraft bekerja.
use crate::archive;
use crate::base::*;
use crate::net::{Net, Req};
use base64::Engine;
use sha2::{Digest, Sha256, Sha512};
use std::fs;
use std::io::{BufRead, BufReader, Read};
use std::os::unix::fs::PermissionsExt;
use std::path::{Path, PathBuf};
use std::process::{Child, Command, Stdio};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Mutex;

pub struct Ran { pub code: i32, pub out: String, pub err: String }
type Progress<'a> = &'a (dyn Fn(&str, i32) + Sync);

pub struct Sandbox {
    natives: PathBuf, home: PathBuf, linux: PathBuf, arm: bool, net: Net,
    dns: Box<dyn Fn() -> Vec<String> + Send + Sync>,
    /// Diisi saat pemilik menekan Batal.
    pub stop: AtomicBool,
    /// Beberapa AI bisa dijalankan pada saat yang sama, sedangkan berkas penghubungnya hanya satu.
    links: Mutex<()>,
}

const CAD: &str = "0.72.0";
const RELEASE: &str = "https://github.com/tangency-labs/solidcraft/releases/download/v0.72.0";
const HOME: &str = "home/studio";
const LINUX_MARK: &str = "terpasang-linux";
const CAD_MARK: &str = "terpasang-solidcraft";
const CLAUDE_MARK: &str = "terpasang-claude";
const WEB_MARK: &str = "terpasang-web";
const BLENDER_MARK: &str = "terpasang-blender";
const OPENCODE_MARK: &str = "terpasang-opencode";
const GOOGLE_MARK: &str = "terpasang-antigravity";
const CODEX_MARK: &str = "terpasang-codex";

/// Folder kosong untuk AI yang hanya menjawab teks.
pub const IDLE: &str = "/home/studio/kosong";
pub const CERTS: &str = "/opt/certs.pem";
const ROOT_PATH: &str = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";

impl Sandbox {
    pub fn new(files: &Path, natives: PathBuf, arm: bool, dns: Box<dyn Fn() -> Vec<String> + Send + Sync>) -> Sandbox {
        let home = files.join("bengkel");
        Sandbox { natives, linux: home.join("linux"), home, arm, net: Net::new(1), dns, stop: AtomicBool::new(false), links: Mutex::new(()) }
    }
    pub fn work(&self) -> PathBuf { self.home.join("kerja") }
    pub fn web(&self) -> PathBuf { self.home.join("web") }
    pub fn page(&self) -> PathBuf { self.linux.join("tmp/buka") }
    /// Ponsel 32-bit tidak punya Claude Code maupun alat 3D-nya.
    pub fn supported(&self) -> bool { self.natives.join("libproot.so").exists() }
    fn has(&self, m: &str) -> bool { self.home.join(m).exists() }
    fn mark(&self, m: &str, text: &str) -> Res<()> { Ok(fs::write(self.home.join(m), text)?) }
    pub fn installed(&self) -> bool { [LINUX_MARK, CAD_MARK, CLAUDE_MARK].iter().all(|m| self.has(m)) }
    pub fn has_blender(&self) -> bool { self.installed() && self.has(BLENDER_MARK) }
    pub fn has_web(&self) -> bool { self.has(WEB_MARK) }
    pub fn has_open_code(&self) -> bool { self.installed() && self.has(OPENCODE_MARK) }
    pub fn has_antigravity(&self) -> bool { self.installed() && self.has(GOOGLE_MARK) }
    pub fn has_codex(&self) -> bool { self.installed() && self.has(CODEX_MARK) }
    /// Berkas arahan baru untuk satu tugas Codex, dan tempatnya bila dilihat dari dalam Linux mini. Dua tugas bisa berjalan bersamaan.
    pub fn orders(&self) -> (PathBuf, String) { let n = format!("tmp/arahan-{}.md", random_hex(4)); (self.linux.join(&n), format!("/{n}")) }
    /// Berkas di folder kerja menurut alamatnya di dalam Linux mini.
    pub fn outside(&self, inside: &str) -> Option<PathBuf> { Some(self.work().join(inside.strip_prefix("/kerja/")?)) }
    pub fn claude_version(&self) -> String { fs::read_to_string(self.home.join(CLAUDE_MARK)).unwrap_or_default() }
    fn alive(&self) -> Res<()> { if self.stop.load(Ordering::Relaxed) { Err(fail("Dibatalkan")) } else { Ok(()) } }

    pub fn install(&self, progress: Progress) -> Res<()> {
        if !self.supported() { return Err(fail("Ponsel ini 32-bit. Bengkel 3D butuh ponsel 64-bit.")) }
        fs::create_dir_all(&self.home)?;
        let free = free_space(&self.home);
        if !self.installed() && free < 2_500_000_000 { return Err(fail(format!("Ruang kosong kurang: butuh sekitar 2,5 GB, tersedia {} MB", free / 1_000_000))) }
        if !self.has(LINUX_MARK) {
            let (abi, sum) = if self.arm { ("arm64", "a91d5a93010193712d346d761372b7c9db6dfcf093893161c64ca107f05914f2") } else { ("amd64", "e77b6f10c2590cef872b33ee9f635a0e3fd1f57fb074c0e52b5c7f56147a0c86") };
            let url = format!("https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.5-base-{abi}.tar.gz");
            self.fetch("ubuntu.tgz", &url, Sum::Sha256(sum), "Linux mini", progress, |f| {
                let _ = fs::remove_dir_all(&self.linux);
                archive::untar(fs::File::open(f)?, &self.linux, |p| Some(p.into()))?;
                self.prepare()
            })?;
            self.mark(LINUX_MARK, "24.04.5")?;
        }
        if !self.has(CAD_MARK) {
            let (abi, sum) = if self.arm { ("aarch64", "b15b84c53e5542c79968c2b956a1619ee75012014be09e11b98ae105227d30f4") } else { ("x86_64", "aa2f790bba631ac9d3760b31ae58901d9f8fe043df7d9323fe83077f76f3ec47") };
            let name = format!("solidcraft-cli-{CAD}-linux-{abi}");
            self.fetch("solidcraft.tgz", &format!("{RELEASE}/{name}.tar.gz"), Sum::Sha256(sum), "SolidCraft", progress, |f| {
                archive::untar(fs::File::open(f)?, &self.linux.join("opt/solidcraft"), |p| Some(p.strip_prefix(&name).unwrap_or(p).trim_start_matches('/').into()))
            })?;
            self.mark(CAD_MARK, CAD)?;
        }
        self.update_claude(progress)?;
        if !self.has(BLENDER_MARK) { self.install_blender(progress)? }
        Ok(())
    }

    pub fn update_claude(&self, progress: Progress) -> Res<()> { self.from_npm(&format!("@anthropic-ai/claude-code-linux-{}/latest", self.abi()), "claude", "Claude Code", CLAUDE_MARK, progress) }

    /// OpenCode: pintu gratis ke DeepSeek dan model lain, tanpa akun dan tanpa kunci.
    pub fn install_open_code(&self, progress: Progress) -> Res<()> { self.room()?; self.extras()?; self.from_npm(&format!("opencode-linux-{}/latest", self.abi()), "opencode", "OpenCode", OPENCODE_MARK, progress) }

    /// Codex CLI resmi OpenAI; dijalankan apa adanya dan mengurus login ChatGPT-nya sendiri.
    pub fn install_codex(&self, progress: Progress) -> Res<()> { self.room()?; self.extras()?; self.from_npm(&format!("@openai/codex/linux-{}", self.abi()), "codex", "Codex", CODEX_MARK, progress) }

    /// Antigravity CLI resmi Google; dijalankan apa adanya dan mengurus loginnya sendiri.
    pub fn install_antigravity(&self, progress: Progress) -> Res<()> {
        self.room()?; self.extras()?;
        let r = self.net.send(Req::get(format!("https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/linux_{}.json", if self.arm { "arm64" } else { "amd64" })))?.json;
        let (Some(version), Some(url), Some(sum)) = (r["version"].text(), r["url"].text().filter(|u| u.starts_with("https://")), r["sha512"].text().and_then(|s| unhex(&s))) else { return Err(refused("Rilis Antigravity tidak ditemukan")) };
        self.program("antigravity", &version, &url, sum, "Antigravity", GOOGLE_MARK, progress)
    }

    fn room(&self) -> Res<()> {
        if !self.installed() { return Err(fail("Pasang bengkel dulu")) }
        let free = free_space(&self.home);
        if free < 1_200_000_000 { Err(fail(format!("Ruang kosong kurang: butuh sekitar 1,2 GB, tersedia {} MB", free / 1_000_000))) } else { Ok(()) }
    }
    /// Folder kosong tempat AI bekerja, dan sertifikat situs milik ponsel karena Linux mini ini tidak membawanya.
    fn extras(&self) -> Res<()> {
        fs::create_dir_all(self.linux.join(IDLE.trim_start_matches('/')))?;
        let all = ["/apex/com.android.conscrypt/cacerts", "/system/etc/security/cacerts"].iter().find_map(|d| {
            let t: String = fs::read_dir(d).ok()?.flatten().filter_map(|f| fs::read_to_string(f.path()).ok()).filter_map(|t| Some(format!("{}\n", &t[t.find("-----BEGIN CERTIFICATE-----")?..t.find("-----END CERTIFICATE-----")? + 25]))).collect();
            (!t.is_empty()).then_some(t)
        });
        if let Some(t) = all { fs::write(self.linux.join(CERTS.trim_start_matches('/')), t)? }
        Ok(())
    }

    /// Memasang rilis terbaru dari npm, apa adanya; keasliannya dicek dengan sidik dari registri.
    fn abi(&self) -> &'static str { if self.arm { "arm64" } else { "x64" } }
    fn from_npm(&self, release: &str, place: &str, label: &str, mark: &str, progress: Progress) -> Res<()> {
        let r = self.net.send(Req::get(format!("https://registry.npmjs.org/{release}")))?.json;
        let lost = |what: &str| refused(format!("{what} {label} tidak ditemukan"));
        let version = r["version"].text().ok_or_else(|| lost("Versi"))?;
        let sum = r["dist"]["integrity"].text().and_then(|s| base64::engine::general_purpose::STANDARD.decode(s.strip_prefix("sha512-")?).ok()).ok_or_else(|| lost("Sidik"))?;
        let url = r["dist"]["tarball"].text().ok_or_else(|| lost("Alamat"))?;
        self.program(place, &version, &url, sum, label, mark, progress)
    }
    fn program(&self, place: &str, version: &str, url: &str, sum: Vec<u8>, label: &str, mark: &str, progress: Progress) -> Res<()> {
        if fs::read_to_string(self.home.join(mark)).is_ok_and(|v| v == version) { return Ok(()) }
        self.fetch(&format!("{place}-{version}.tgz"), url, Sum::Sha512(sum), label, progress, |f| {
            let (fresh, place) = (self.linux.join(format!("opt/{place}-baru")), self.linux.join("opt").join(place));
            let _ = fs::remove_dir_all(&fresh);
            archive::untar(fs::File::open(f)?, &fresh, |p| packed(p))?;
            let _ = fs::remove_dir_all(&place);
            Ok(fs::rename(&fresh, &place)?)
        })?;
        self.mark(mark, version)
    }

    pub fn install_web(&self, progress: Progress) -> Res<()> {
        let name = format!("solidcraft-web-{CAD}");
        self.fetch("web.zip", &format!("{RELEASE}/{name}.zip"), Sum::Sha256("ad481a30378412947082469cfeeccb486871528dc42a4a4ce4700d747c572409"), "SolidCraft Web", progress, |f| {
            let _ = fs::remove_dir_all(self.web());
            archive::unzip(f, &self.web(), &format!("{name}/"))
        })?;
        self.mark(WEB_MARK, CAD)
    }

    /// Blender dari arsip resmi Ubuntu; apt memeriksa tanda tangan paketnya.
    fn install_blender(&self, progress: Progress) -> Res<()> {
        // Berkas bengkel bisa diunduh ulang, jadi dpkg tidak perlu menunggu disk per berkas; dokumentasi dan terjemahan tidak dipakai.
        let conf = self.linux.join("etc/dpkg/dpkg.cfg.d"); fs::create_dir_all(&conf)?;
        fs::write(conf.join("studio"), "force-unsafe-io\npath-exclude=/usr/share/doc/*\npath-exclude=/usr/share/man/*\npath-exclude=/usr/share/locale/*\n")?;
        const APT: [&str; 7] = ["-o", "APT::Sandbox::User=root", "-o", "Acquire::Retries=5", "-o", "Dpkg::Use-Pty=0", "-y"];
        let run = |label: &str, tail: &[&str]| -> Res<()> {
            progress(label, 0);
            // apt menutup saluran statusnya bagi skrip paket, jadi tidak boleh sama dengan stdout.
            let mut args = vec!["/bin/sh", "-c", "exec /usr/bin/apt-get \"$@\" 3>&1", "apt-get"]; args.extend(APT); args.extend(["-o", "APT::Status-Fd=3"]); args.extend(tail);
            let env = [("DEBIAN_FRONTEND", "noninteractive"), ("PATH", ROOT_PATH)];
            let r = self.run_as(&args, 180, &env, true, &|line| {
                // Baris status apt: jenis:paket:persen:keterangan
                let p: Vec<&str> = line.splitn(4, ':').collect();
                if p.len() == 4 && p[0].ends_with("status") { if let Ok(pct) = p[2].parse::<f32>() { progress(if p[0] == "dlstatus" { "Mengunduh Blender" } else { "Memasang Blender" }, pct as i32) } }
            })?;
            let _ = fs::write(self.home.join("blender.log"), format!("{}\n{}", r.out, r.err));
            if r.code == 0 { Ok(()) } else { Err(fail(format!("Blender tidak bisa dipasang: {}", tail_of(&r)))) }
        };
        // Pemasangan yang terputus dirapikan dulu; tanpa ini apt menolak bekerja.
        let _ = self.run_as(&["/usr/bin/dpkg", "--configure", "-a"], 60, &[("DEBIAN_FRONTEND", "noninteractive"), ("PATH", ROOT_PATH)], true, &|_| ());
        run("Memeriksa paket Blender", &["update"])?;
        run("Mengunduh Blender", &["install", "--fix-broken", "--no-install-recommends", "blender", "python3-numpy"])?;
        let _ = self.run_as(&["/usr/bin/apt-get", "clean"], 5, &[], true, &|_| ());
        self.mark(BLENDER_MARK, "24.04")
    }

    pub fn remove(&self) {
        // Tanda dihapus lebih dulu supaya pemasangan yang terpotong tidak dianggap utuh.
        for m in [LINUX_MARK, CAD_MARK, CLAUDE_MARK, WEB_MARK, BLENDER_MARK, OPENCODE_MARK, GOOGLE_MARK, CODEX_MARK] { let _ = fs::remove_file(self.home.join(m)); }
        let _ = fs::remove_dir_all(&self.home);
    }

    fn prepare(&self) -> Res<()> {
        let l = &self.linux;
        for d in [HOME, "opt/bin", "opt/proc", "kerja"] { fs::create_dir_all(l.join(d))? }
        // SAFETY: getuid tidak punya prasyarat dan tidak pernah gagal.
        let uid = unsafe { libc::getuid() };
        let add = |f: &str, t: String| -> Res<()> { let old = fs::read_to_string(l.join(f)).unwrap_or_default(); Ok(fs::write(l.join(f), old + &t)?) };
        add("etc/passwd", format!("studio:x:{uid}:{uid}:Studio:/{HOME}:/bin/sh\n"))?;
        add("etc/group", format!("studio:x:{uid}:\n"))?;
        fs::write(l.join("etc/hosts"), "127.0.0.1 localhost\n::1 localhost\n")?;
        // Claude Code memanggil "peramban"; alamatnya ditaruh di berkas lalu dibuka aplikasi di peramban ponsel.
        let browser = l.join("opt/bin/buka-browser");
        fs::write(&browser, "#!/bin/sh\nprintf '%s' \"$1\" > /tmp/buka.baru && mv /tmp/buka.baru /tmp/buka\n")?;
        fs::set_permissions(&browser, fs::Permissions::from_mode(0o755))?;
        // Sebagian /proc tertutup untuk aplikasi Android, padahal programnya membaca info CPU dari sana.
        let cpus = std::thread::available_parallelism().map_or(4, |n| n.get());
        let mut stat = String::from("cpu  1000 0 1000 100000 0 0 0 0 0 0\n");
        for i in 0..cpus { stat += &format!("cpu{i} 100 0 100 10000 0 0 0 0 0 0\n") }
        fs::write(l.join("opt/proc/stat"), stat + "ctxt 100000\nbtime 1700000000\nprocesses 1000\nprocs_running 1\nprocs_blocked 0\n")?;
        fs::write(l.join("opt/proc/loadavg"), "0.10 0.10 0.10 1/100 1000\n")?;
        fs::write(l.join("opt/proc/uptime"), "100000.00 100000.00\n")?;
        Ok(fs::write(l.join("opt/proc/version"), "Linux version 6.1.0 (studio@studio) #1 SMP PREEMPT\n")?)
    }

    /// Menyiapkan proses di dalam Linux mini. Folder kerja terlihat sebagai /kerja. [root]: uid 0 tiruan untuk apt.
    pub fn spawn(&self, args: &[&str], extra: &[(&str, &str)], root: bool) -> Res<Child> {
        let libs = self.home.join("lib"); let tmp = self.home.join("tmp");
        for d in [&libs, &tmp, &self.work()] { fs::create_dir_all(d)? }
        // Folder pustaka berpindah tiap aplikasi diperbarui, jadi tautannya dibuat ulang.
        let (link, lib) = (libs.join("libtalloc.so.2"), self.natives.join("libtalloc.so"));
        let (resolv, dns) = (self.linux.join("etc/resolv.conf"), (self.dns)().iter().map(|d| format!("nameserver {d}\n")).collect::<String>());
        {
            // Hanya diganti bila berubah, dan sekaligus, supaya proses lain yang sedang mulai tidak kehilangan berkasnya.
            let _one = self.links.lock().unwrap_or_else(|e| e.into_inner());
            if fs::read_link(&link).ok().as_ref() != Some(&lib) { let new = libs.join("baru"); let _ = fs::remove_file(&new); std::os::unix::fs::symlink(&lib, &new)?; fs::rename(&new, &link)? }
            if fs::symlink_metadata(&resolv).map_or(true, |m| m.is_symlink()) || fs::read_to_string(&resolv).ok().as_ref() != Some(&dns) { let new = resolv.with_extension("baru"); fs::write(&new, &dns)?; fs::rename(&new, &resolv)? }
        }

        let mut c = Command::new(self.natives.join("libproot.so"));
        c.args(["--kill-on-exit", "--link2symlink", "-w", "/kerja", "-r"]).arg(&self.linux);
        if root { c.arg("-0"); }
        for b in ["/dev".into(), "/proc".into(), "/sys".into(), format!("{}:/kerja", self.work().display()), format!("{}:/dev/shm", tmp.display())] { c.args(["-b", &b]); }
        for f in ["stat", "loadavg", "uptime", "version"] {
            let open = fs::File::open(format!("/proc/{f}")).and_then(|mut s| s.read(&mut [0u8; 1])).is_ok();
            if !open { c.args(["-b", &format!("{}/opt/proc/{f}:/proc/{f}", self.linux.display())]); }
        }
        c.args(["/usr/bin/env", "-i"]);
        let base = [
            ("HOME", if root { "/root" } else { "/home/studio" }), ("USER", if root { "root" } else { "studio" }), ("PATH", "/opt/bin:/opt/claude:/opt/solidcraft:/usr/bin:/bin"),
            ("LANG", "C.UTF-8"), ("TERM", "dumb"), ("TMPDIR", "/tmp"), ("BROWSER", "/opt/bin/buka-browser"), ("DISABLE_AUTOUPDATER", "1"),
        ];
        for (k, v) in base.iter().filter(|(k, _)| !extra.iter().any(|e| e.0 == *k)).chain(extra) { c.arg(format!("{k}={v}")); }
        c.args(args).current_dir(&self.home).env("PROOT_LOADER", self.natives.join("libproot-loader.so")).env("PROOT_TMP_DIR", &tmp)
            .env("LD_LIBRARY_PATH", format!("{}:{}", libs.display(), self.natives.display()))
            .stdin(Stdio::piped()).stdout(Stdio::piped()).stderr(Stdio::piped());
        Ok(c.spawn()?)
    }

    pub fn run(&self, args: &[&str], minutes: i64, extra: &[(&str, &str)]) -> Res<Ran> { self.run_as(args, minutes, extra, false, &|_| ()) }

    /// Menjalankan sampai selesai; prosesnya dihentikan bila lewat waktu atau dibatalkan.
    pub fn run_as(&self, args: &[&str], minutes: i64, extra: &[(&str, &str)], root: bool, line: &(dyn Fn(&str) + Sync)) -> Res<Ran> {
        self.run_until(args, minutes, extra, root, &|l, _| { line(l); false }, true)
    }

    /// [enough] melihat tiap baris (true: dari saluran galat) dan mengakhiri prosesnya begitu hasilnya sudah jelas; kodenya lalu -1.
    /// [heed] false: tidak ikut berhenti saat pemilik membatalkan pemasangan.
    pub fn run_until(&self, args: &[&str], minutes: i64, extra: &[(&str, &str)], root: bool, enough: &(dyn Fn(&str, bool) -> bool + Sync), heed: bool) -> Res<Ran> {
        let done = AtomicBool::new(false); let done = &done;
        let mut p = Guard(self.spawn(args, extra, root)?);
        drop(p.0.stdin.take());
        let (out, err) = (p.0.stdout.take().unwrap(), p.0.stderr.take().unwrap());
        std::thread::scope(|s| {
            let out = s.spawn(move || { let mut all = String::new(); for l in BufReader::new(out).split(b'\n').map_while(Result::ok) { let l = String::from_utf8_lossy(&l); if !is_status(&l) { all.push_str(&l); all.push('\n') } if enough(&l, false) { done.store(true, Ordering::Relaxed) } } all });
            let err = s.spawn(move || { let mut all = String::new(); for l in BufReader::new(err).split(b'\n').map_while(Result::ok) { let l = String::from_utf8_lossy(&l); all.push_str(&l); all.push('\n'); if enough(&l, true) { done.store(true, Ordering::Relaxed) } } all });
            let until = std::time::Instant::now() + std::time::Duration::from_secs(minutes as u64 * 60);
            let ended = loop {
                if let Some(status) = p.0.try_wait()? { break Ok(status.code().unwrap_or(-1)) }
                if done.load(Ordering::Relaxed) { break Ok(-1) }
                if heed { if let Err(e) = self.alive() { break Err(e) } }
                if std::time::Instant::now() > until { break Err(fail(format!("{} tidak selesai dalam {minutes} menit", args[0].rsplit('/').next().unwrap()))) }
                sleep(100);
            };
            p.stop();
            let (out, err) = (out.join().unwrap_or_default(), err.join().unwrap_or_default());
            Ok(Ran { code: ended?, out, err })
        })
    }

    fn fetch(&self, name: &str, url: &str, sum: Sum, label: &str, progress: Progress, unpack: impl Fn(&Path) -> Res<()>) -> Res<()> {
        let dir = self.home.join("unduhan"); fs::create_dir_all(&dir)?;
        let file = dir.join(name);
        self.net.download(url, &file, label, &|pct| { progress(&format!("Mengunduh {label}"), pct); self.alive() })?;
        progress(&format!("Memeriksa dan memasang {label}"), 100);
        if !sum.matches(&file)? { fs::remove_file(&file)?; return Err(fail(format!("Unduhan {label} rusak, coba lagi"))) }
        unpack(&file)?;
        Ok(fs::remove_file(&file)?)
    }
}

/// Tempat satu berkas dari paket npm. Codex menaruh programnya di vendor/<jenis prosesor>/, dan alat suaranya tidak dipakai.
pub fn packed(p: &str) -> Option<String> {
    let p = p.strip_prefix("package/").unwrap_or(p);
    let p = match p.strip_prefix("vendor/") { Some(x) => x.split_once('/')?.1, None => p };
    (!p.starts_with("codex-resources/voice")).then(|| p.into())
}

/// Baris status apt; tidak berguna di pesan galat.
fn is_status(l: &str) -> bool { ["dlstatus:", "pmstatus:", "pmerror:"].iter().any(|k| l.starts_with(k)) }

pub fn tail_of(r: &Ran) -> String { tail(format!("{}\n{}", r.out.trim(), r.err.trim()).trim(), 600) }

/// Proses yang pasti dihentikan. PRoot dengan --kill-on-exit ikut mematikan anak-anaknya bila diberi SIGTERM, bukan SIGKILL.
pub struct Guard(pub Child);
impl Guard {
    pub fn stop(&mut self) {
        if !matches!(self.0.try_wait(), Ok(None)) { return }
        // SAFETY: anak ini belum dipanen (try_wait None), jadi nomornya pasti masih miliknya.
        unsafe { libc::kill(self.0.id() as i32, libc::SIGTERM) };
        for _ in 0..30 { sleep(100); if !matches!(self.0.try_wait(), Ok(None)) { return } }
        let _ = self.0.kill(); let _ = self.0.wait();
    }
}
impl Drop for Guard { fn drop(&mut self) { self.stop() } }

fn unhex(s: &str) -> Option<Vec<u8>> { (s.len() % 2 == 0 && s.is_ascii()).then(|| (0..s.len()).step_by(2).map(|i| u8::from_str_radix(&s[i..i + 2], 16).ok()).collect::<Option<Vec<u8>>>())? }

enum Sum { Sha256(&'static str), Sha512(Vec<u8>) }
impl Sum {
    fn matches(&self, f: &Path) -> Res<bool> {
        fn digest<D: Digest + std::io::Write>(f: &Path) -> Res<Vec<u8>> { let mut d = D::new(); std::io::copy(&mut fs::File::open(f)?, &mut d)?; Ok(d.finalize().to_vec()) }
        Ok(match self { Sum::Sha256(s) => hex(&digest::<Sha256>(f)?) == *s, Sum::Sha512(s) => digest::<Sha512>(f)? == *s })
    }
}

pub(crate) fn free_space(p: &Path) -> u64 {
    let Ok(c) = std::ffi::CString::new(p.to_string_lossy().as_bytes()) else { return 0 };
    // SAFETY: jalur berakhiran nol dan struct keluaran sah selama pemanggilan.
    unsafe { let mut s: libc::statvfs = std::mem::zeroed(); if libc::statvfs(c.as_ptr(), &mut s) == 0 { s.f_bavail as u64 * s.f_frsize as u64 } else { 0 } }
}
