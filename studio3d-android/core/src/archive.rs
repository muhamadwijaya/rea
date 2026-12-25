//! Pembuka arsip untuk rootfs Ubuntu, paket npm, dan rilis SolidCraft.
use crate::base::*;
use std::fs;
use std::io::Read;
use std::os::unix::fs::PermissionsExt;
use std::path::{Component, Path, PathBuf};

fn inside(root: &Path, path: &str) -> Res<PathBuf> {
    let p = Path::new(path);
    if p.components().any(|c| !matches!(c, Component::Normal(_) | Component::CurDir)) { return Err(fail(format!("Arsip menunjuk ke luar folder: {path}"))) }
    Ok(root.join(p))
}

/// [place] menentukan jalur tujuan relatif untuk tiap entri, atau None untuk melewatinya.
pub fn untar(gz: impl Read, into: &Path, place: impl Fn(&str) -> Option<String>) -> Res<()> {
    fs::create_dir_all(into)?;
    let mut tar = tar::Archive::new(flate2::read::GzDecoder::new(gz));
    let clean = |s: String| s.trim_start_matches("./").trim_end_matches('/').to_string();
    // Izin folder dipasang terakhir supaya folder yang hanya bisa dibaca tetap bisa diisi.
    let mut folders = vec![];
    for e in tar.entries()? {
        let mut e = e?;
        let Some(to) = place(&clean(String::from_utf8_lossy(&e.path_bytes()).into())).filter(|p| !p.is_empty()) else { continue };
        let to = inside(into, &to)?;
        let mode = e.header().mode().unwrap_or(0o644) & 0o777;
        let link = e.link_name_bytes().map(|b| String::from_utf8_lossy(&b).into_owned());
        if let Some(dir) = to.parent() { fs::create_dir_all(dir)?; }
        match e.header().entry_type() {
            tar::EntryType::Directory => { fs::create_dir_all(&to)?; folders.push((to, mode | 0o700)) }
            tar::EntryType::Symlink => { let _ = fs::remove_file(&to); std::os::unix::fs::symlink(link.unwrap_or_default(), &to)? }
            tar::EntryType::Link => {
                // Android melarang hard link di data aplikasi, jadi isinya disalin.
                let from = place(&clean(link.unwrap_or_default())).ok_or_else(|| fail("Tautan arsip tidak lengkap"))?;
                fs::copy(inside(into, &from)?, &to)?;
            }
            t if t.is_file() => {
                // Berkas lama dihapus dulu supaya tautan di tempat itu tidak ditulisi tembus.
                let _ = fs::remove_file(&to);
                std::io::copy(&mut e, &mut fs::File::create(&to)?)?;
                fs::set_permissions(&to, fs::Permissions::from_mode(mode | 0o600))?;
            }
            _ => {}
        }
    }
    for (dir, mode) in folders { fs::set_permissions(dir, fs::Permissions::from_mode(mode))? }
    Ok(())
}

pub fn unzip(file: &Path, into: &Path, prefix: &str) -> Res<()> {
    let bad = |e: zip::result::ZipError| fail(format!("Arsip zip rusak: {e}"));
    let mut z = zip::ZipArchive::new(fs::File::open(file)?).map_err(bad)?;
    for i in 0..z.len() {
        let mut e = z.by_index(i).map_err(bad)?;
        if e.is_dir() { continue }
        let name = e.name().to_string();
        let to = inside(into, name.strip_prefix(prefix).unwrap_or(&name))?;
        fs::create_dir_all(to.parent().unwrap())?;
        std::io::copy(&mut e, &mut fs::File::create(to)?)?;
    }
    Ok(())
}
