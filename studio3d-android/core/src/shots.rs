//! Penyutradaraan satu adegan: kapan tiap benda muncul dan dari mana kamera melihatnya.
use crate::model::*;
use crate::transcript::WordTime;
use serde::Serialize;

/// Satu potongan gambar. [on]: -1 seluruh adegan, 0 benda utama, 1 dan seterusnya benda tambahan.
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Cut { pub at: f32, pub view: CameraMove, pub on: i64 }

/// Jarak terpendek antarpotongan, supaya gambarnya sempat dilihat.
const SHORT: f32 = 1.3;
/// Lebih lama dari ini satu sudut kamera terasa diam.
const LONG: f32 = 3.0;

fn plain(w: &str) -> String { w.chars().filter(|c| c.is_alphanumeric()).flat_map(char::to_lowercase).collect() }

/// Detik munculnya tiap benda tambahan: tepat saat namanya diucapkan. Yang tidak disebut persis dibagi rata di sepanjang kalimat.
pub fn cues(shot: &Shot, words: &[WordTime]) -> Vec<f32> {
    let said: Vec<String> = words.iter().map(|w| plain(&w.word)).collect(); let end = words.last().map_or(0.0, |w| w.end);
    let n = shot.extras.len().min(EXTRAS);
    shot.extras.iter().take(n).enumerate().map(|(k, x)| {
        let want: Vec<String> = x.say.split_whitespace().map(plain).filter(|w| !w.is_empty()).collect();
        let whole = (!want.is_empty()).then(|| said.windows(want.len()).position(|w| w == want)).flatten();
        // Akhiran seperti "ginjalnya" tetap dianggap kata yang sama.
        let near = || want.iter().filter(|w| w.chars().count() > 3).find_map(|w| said.iter().position(|s| s.starts_with(w.as_str())));
        whole.or_else(near).map_or(end * (k + 1) as f32 / (n + 1) as f32, |i| words[i].start)
    }).collect()
}

/// Potongan gambar sepanjang adegan [index]. [ready]: benda tambahan mana yang modelnya memang ada.
pub fn cuts(shot: &Shot, index: usize, seconds: f32, cues: &[f32], ready: &[bool]) -> Vec<Cut> {
    use CameraMove as C;
    let mut out = vec![Cut { at: 0.0, view: shot.camera, on: -1 }];
    let mut order: Vec<(usize, f32)> = cues.iter().copied().enumerate().filter(|(k, _)| ready.get(*k) == Some(&true)).collect();
    order.sort_by(|a, b| a.1.total_cmp(&b.1));
    for (k, t) in order {
        let at = (t - 0.1).max(out[out.len() - 1].at + SHORT);
        if at + SHORT <= seconds { out.push(Cut { at, view: [C::CLOSE_UP, C::MENDEKAT, C::RENDAH][(k + index) % 3], on: k as i64 + 1 }) }
    }
    // Sela yang panjang dipecah dengan sudut lain, bergantian antara dekat dan luas.
    let mut full: Vec<Cut> = vec![]; let mut turn = index;
    for (i, c) in out.iter().enumerate() {
        let end = out.get(i + 1).map_or(seconds, |n| n.at); let parts = ((end - c.at) / LONG).ceil().max(1.0) as usize; let step = (end - c.at) / parts as f32;
        full.push(c.clone());
        for p in 1..parts {
            let last = full[full.len() - 1].view; let near = p % 2 == 1 && shot.robot != Presenter::UTAMA;
            let views: &[C] = if near { &[C::CLOSE_UP, C::RENDAH, C::MENDEKAT] } else { &[C::ORBIT, C::TURUN_DARI_ATAS, C::MENJAUH, C::GESER_SAMPING] };
            turn += 1; let view = if views[turn % views.len()] == last { views[(turn + 1) % views.len()] } else { views[turn % views.len()] };
            full.push(Cut { at: c.at + step * p as f32, view, on: if near { 0 } else { -1 } });
        }
    }
    full
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::transcript::time_words;
    #[test]
    fn kamera_berpindah_ke_benda_saat_namanya_diucapkan() {
        let mut s = crate::app::sample().shots[0].clone(); let line = "Air dari ginjalmu turun lewat ureter lalu masuk ke kandung kemih sampai penuh.";
        s.extras = [("ginjal", "kidney"), ("kandung kemih", "bladder"), ("batu", "stone")].map(|(say, find)| Extra { find: find.into(), hero: find.into(), say: say.into() }).into();
        let words = time_words(line, 8.0); let q = cues(&s, &words); let at = |w: &str| words.iter().find(|x| x.word.starts_with(w)).unwrap().start;
        assert_eq!((q[0], q[1], q[2]), (at("ginjal"), at("kandung"), 8.0 * 3.0 / 4.0));
        let c = cuts(&s, 0, 8.3, &q, &[true, true, false]);
        assert_eq!(c[0].at, 0.0); assert!(c.iter().any(|x| x.on == 1) && c.iter().any(|x| x.on == 2) && !c.iter().any(|x| x.on == 3), "{c:?}");
        assert!(c.windows(2).all(|w| w[1].at - w[0].at >= SHORT - 0.01 && w[1].at - w[0].at <= LONG + 0.01), "{c:?}"); assert!(8.3 - c.last().unwrap().at >= SHORT - 0.01);
    }
}
