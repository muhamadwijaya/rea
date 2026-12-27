//! Merapikan MP4 untuk Reels: Meta meminta daftar isinya (moov) di depan dan tanpa edit list, sedangkan MediaMuxer Android menaruhnya di belakang.
use crate::base::*;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::Path;

struct Part { name: [u8; 4], from: u64, size: u64 }

fn head(b: &[u8], left: u64) -> Option<([u8; 4], u64, u64)> {
    let n = u32::from_be_bytes(b.get(..4)?.try_into().ok()?) as u64;
    let (size, skip) = match n { 0 => (left, 8), 1 => (u64::from_be_bytes(b.get(8..16)?.try_into().ok()?), 16), n => (n, 8) };
    (size >= skip && size <= left).then_some((b[4..8].try_into().ok()?, size, skip))
}

fn parts(f: &mut File) -> Option<Vec<Part>> {
    let end = f.metadata().ok()?.len(); let mut at = 0; let mut all = vec![];
    while at < end {
        let mut b = vec![]; f.seek(SeekFrom::Start(at)).ok()?; Read::by_ref(f).take(16).read_to_end(&mut b).ok()?;
        let (name, size, _) = head(&b, end - at)?;
        all.push(Part { name, from: at, size }); at += size;
    }
    Some(all)
}

/// Mengunjungi kotak di dalam moov. [see] menerima nama dan letak kotaknya beserta awal isinya.
fn walk(b: &mut [u8], from: usize, to: usize, see: &mut dyn FnMut(&mut [u8], &[u8; 4], usize, usize, usize)) -> Option<()> {
    let mut at = from;
    while at < to {
        let (name, size, skip) = head(&b[at..to], (to - at) as u64)?; let (end, body) = (at + size as usize, at + skip as usize);
        see(b, &name, at, body, end);
        if matches!(&name, b"moov" | b"trak" | b"mdia" | b"minf" | b"stbl") { walk(b, body, end, see)? }
        at = end;
    }
    Some(())
}

/// Menulis ulang berkasnya bila perlu. Berkas yang tidak terbaca sebagai MP4 dibiarkan apa adanya.
pub fn web_ready(path: &Path) -> Res<()> {
    let mut f = File::open(path)?;
    let Some(all) = parts(&mut f) else { return Ok(()) };
    let spot = |n: &[u8; 4]| all.iter().position(|p| &p.name == n);
    let (Some(m), Some(d)) = (spot(b"moov"), spot(b"mdat")) else { return Ok(()) };
    if all[m].size > 64 << 20 { return Ok(()) }
    let mut moov = vec![0; all[m].size as usize]; f.seek(SeekFrom::Start(all[m].from))?; f.read_exact(&mut moov)?;
    let n = moov.len(); let mut edits = false;
    if walk(&mut moov, 0, n, &mut |b, name, at, _, _| if name == b"edts" { b[at + 4..at + 8].copy_from_slice(b"free"); edits = true }).is_none() { return Ok(()) }
    if m < d && !edits { return Ok(()) }

    let mut order: Vec<&Part> = all.iter().filter(|p| !matches!(&p.name, b"moov" | b"free" | b"skip" | b"wide")).collect();
    let first = order.iter().position(|p| &p.name != b"ftyp").unwrap_or(order.len());
    order.insert(first, &all[m]);
    let mut to = 0; let places: Vec<(&Part, u64)> = order.iter().map(|p| { let at = to; to += p.size; (*p, at) }).collect();
    let moved = |x: u64| places.iter().find(|(p, _)| x >= p.from && x < p.from + p.size).map(|(p, at)| x - p.from + at);
    let mut ok = true;
    let done = walk(&mut moov, 0, n, &mut |b, name, _, body, end| {
        let wide = match name { b"stco" => 4, b"co64" => 8, _ => return };
        for c in b[(body + 8).min(end)..end].chunks_exact_mut(wide) {
            let old = c.iter().fold(0u64, |a, x| a << 8 | *x as u64);
            match moved(old).filter(|x| wide == 8 || *x <= u32::MAX as u64) { Some(x) => c.copy_from_slice(&x.to_be_bytes()[8 - wide..]), None => ok = false }
        }
    });
    if done.is_none() || !ok { return Ok(()) }

    let tmp = path.with_extension("rapi");
    let wrote = (|| -> Res<()> {
        let mut out = std::io::BufWriter::new(File::create(&tmp)?);
        for (p, _) in &places {
            if &p.name == b"moov" { out.write_all(&moov)?; continue }
            f.seek(SeekFrom::Start(p.from))?;
            if std::io::copy(&mut Read::by_ref(&mut f).take(p.size), &mut out)? != p.size { return Err(fail("Berkas video terpotong saat dirapikan")) }
        }
        out.flush()?; out.get_ref().sync_all()?;
        Ok(std::fs::rename(&tmp, path)?)
    })();
    if wrote.is_err() { let _ = std::fs::remove_file(&tmp); }
    wrote
}
