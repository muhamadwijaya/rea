use crate::base::DAY;
use crate::model::{Job, Media, Platform, Stage};
use crate::social::WEB_ID;
use serde::Serialize;

/// Di bawah ini video dianggap tidak disebarkan platformnya sama sekali.
pub const UNSEEN: i64 = 10;
/// Video terakhir yang dinilai.
const LATEST: usize = 10;

/// Hasil satu cara menerbitkan: berapa video dan tayangan tengahnya.
#[derive(Serialize, Clone, Debug, PartialEq)] pub struct Way { pub name: String, pub videos: usize, pub views: i64 }
/// Seberapa jauh video satu channel disebarkan. [blocked]: video terakhir nyaris tidak disebarkan sama sekali.
#[derive(Serialize, Clone, Debug, Default, PartialEq)] pub struct Reach { pub latest: i64, pub before: i64, pub unseen: usize, pub of: usize, pub blocked: bool, pub ways: Vec<Way>, pub verdict: String, pub steps: Vec<String> }

fn median(mut v: Vec<i64>) -> i64 { v.sort(); if v.is_empty() { 0 } else { (v[(v.len() - 1) / 2] + v[v.len() / 2]) / 2 } }
fn way(j: &Job) -> &'static str { match &j.remote_id { Some(id) if id.starts_with(WEB_ID) => "Lewat login di aplikasi ini", Some(id) if *id == j.id => "Dibagikan sendiri dari ponsel", _ => "Lewat API resmi" } }

/// Hanya video yang umurnya sudah sehari; yang lebih baru memang belum sempat ditonton.
pub fn reach(p: Platform, jobs: &[Job], by_app: bool) -> Reach {
    let mut live: Vec<&Job> = jobs.iter().filter(|j| j.platform == p && j.stage == Stage::LIVE && j.metrics.at - j.published_at >= DAY).collect(); live.sort_by_key(|j| -j.published_at);
    if live.len() < 3 { return Reach { verdict: "Butuh sedikitnya tiga video yang umurnya sudah sehari.".into(), of: live.len(), ..Default::default() } }
    let views = |v: &[&Job]| median(v.iter().map(|j| j.metrics.views).collect());
    let (new, old) = live.split_at(live.len().min(LATEST)); let unseen = new.iter().filter(|j| j.metrics.views < UNSEEN).count();
    let mut r = Reach { latest: views(new), before: views(old), unseen, of: new.len(), blocked: unseen * 2 >= new.len(), ..Default::default() };
    for name in ["Lewat login di aplikasi ini", "Dibagikan sendiri dari ponsel", "Lewat API resmi"] { let v: Vec<&Job> = live.iter().filter(|j| way(j) == name).cloned().collect(); if !v.is_empty() { r.ways.push(Way { name: name.into(), videos: v.len(), views: views(&v) }) } }
    let l = p.media.label();
    r.verdict = if !r.blocked { format!("Penyebarannya wajar: tayangan tengah {} video terakhir {}.", r.of, r.latest) }
        else { format!("{unseen} dari {} video terakhir mendapat kurang dari {UNSEEN} tayangan{}. Angka serendah ini berarti {l} nyaris tidak menyebarkannya, bukan salah jam tayang.", r.of, if old.len() >= 3 && r.before >= UNSEEN * 2 { format!(", padahal video sebelumnya biasanya {}", r.before) } else { String::new() }) };
    if r.blocked {
        r.steps.push(match p.media { Media::TIKTOK => "Buka TikTok, Profil, menu, TikTok Studio, lalu Pemeriksaan akun. Di sana tertulis bila akun atau videonya dibatasi, dan kamu bisa mengajukan banding.".into(), _ => format!("Buka {l} dan lihat Status akun di Pengaturan. Di sana tertulis bila akun atau videonya dibatasi.") });
        if !by_app && p.media != Media::YOUTUBE { r.steps.push(format!("Nyalakan \"Terbitkan lewat aplikasi {l}\" di tab Atur untuk 3-5 video berikutnya, lalu bandingkan angkanya di sini. Ini cara paling pasti untuk tahu apakah jalur otomatisnya yang dibatasi.")) }
        r.steps.push("Turunkan target jadi 1-2 video per hari selama seminggu. Akun baru yang menerbitkan banyak video serupa mudah dianggap spam.".into());
    }
    r
}
