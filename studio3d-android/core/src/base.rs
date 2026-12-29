//! Alat bersama: galat, akses JSON, waktu setempat, dan bentuk keluaran AI.
use serde_json::{json, Value};
use std::fmt;

#[derive(Debug, Clone, PartialEq)]
pub enum Kind {
    /// AI sedang tidak tersedia. Pekerjaan ditunda, bukan gagal.
    Paused,
    /// Server menjawab dan menolak, jadi pasti tidak ada yang terbit.
    Refused(String),
    /// Hasil di server tidak diketahui.
    Unknown,
    /// Menunggu sesuatu yang akan pulih sendiri. Pekerjaan ini saja yang ditunda, yang lain tetap jalan.
    Later,
    /// Isi jawaban AI tidak masuk akal; model lain dicoba.
    Invalid,
    Other,
}

#[derive(Debug, Clone)]
pub struct Fail { pub kind: Kind, pub text: String }
pub type Res<T> = Result<T, Fail>;

impl fmt::Display for Fail { fn fmt(&self, f: &mut fmt::Formatter) -> fmt::Result { f.write_str(&self.text) } }
impl std::error::Error for Fail {}
impl From<std::io::Error> for Fail { fn from(e: std::io::Error) -> Self { fail(e.to_string()) } }
impl From<serde_json::Error> for Fail { fn from(e: serde_json::Error) -> Self { Fail { kind: Kind::Invalid, text: e.to_string() } } }

pub fn fail(text: impl Into<String>) -> Fail { Fail { kind: Kind::Other, text: text.into() } }
pub fn refused(text: impl Into<String>) -> Fail { Fail { kind: Kind::Refused(String::new()), text: text.into() } }
pub fn unknown(text: impl Into<String>) -> Fail { Fail { kind: Kind::Unknown, text: text.into() } }
pub fn paused(text: impl Into<String>) -> Fail { Fail { kind: Kind::Paused, text: text.into() } }
pub fn later(text: impl Into<String>) -> Fail { Fail { kind: Kind::Later, text: text.into() } }
pub fn ensure(ok: bool, text: &str) -> Res<()> { if ok { Ok(()) } else { Err(Fail { kind: Kind::Invalid, text: text.into() }) } }

/// Akses JSON yang tidak pernah panik; isian yang hilang menjadi kosong atau nol.
pub trait Json {
    fn text(&self) -> Option<String>;
    fn long(&self) -> i64;
    fn items(&self) -> &[Value];
}
impl Json for Value {
    fn text(&self) -> Option<String> {
        match self { Value::String(s) => Some(s.clone()), Value::Number(n) => Some(n.to_string()), Value::Bool(b) => Some(b.to_string()), _ => None }
    }
    fn long(&self) -> i64 {
        match self {
            Value::Number(n) => n.as_i64().or_else(|| n.as_f64().map(|f| f as i64)).unwrap_or(0),
            Value::String(s) => s.parse().unwrap_or(0),
            _ => 0,
        }
    }
    fn items(&self) -> &[Value] { self.as_array().map(|a| a.as_slice()).unwrap_or(&[]) }
}

pub const MINUTE: i64 = 60_000;
pub const HOUR: i64 = 60 * MINUTE;
pub const DAY: i64 = 24 * HOUR;

pub fn now() -> i64 { std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0) }
pub fn sleep(ms: i64) { std::thread::sleep(std::time::Duration::from_millis(ms.max(0) as u64)) }

/// Waktu menurut zona ponsel; zona dibaca libc supaya ikut berubah saat pemilik bepergian.
#[derive(Debug, Clone, Copy, PartialEq)]
pub struct Local { pub year: i32, pub month: i32, pub day: i32, pub hour: i32, pub minute: i32, /** 1 = Senin */ pub weekday: i32, pub offset: i64 }

impl Local {
    pub fn of(ms: i64) -> Local {
        let t = ms.div_euclid(1000) as libc::time_t;
        // SAFETY: kedua penunjuk sah selama pemanggilan; localtime_r aman antar-thread.
        let tm = unsafe { let mut tm: libc::tm = std::mem::zeroed(); libc::localtime_r(&t, &mut tm); tm };
        Local {
            year: tm.tm_year + 1900, month: tm.tm_mon + 1, day: tm.tm_mday, hour: tm.tm_hour, minute: tm.tm_min,
            weekday: (tm.tm_wday + 6) % 7 + 1, offset: tm.tm_gmtoff as i64,
        }
    }
    /// Pukul [hour] pada [days] hari setelah tanggal ini.
    pub fn at(&self, days: i32, hour: i32) -> i64 {
        // SAFETY: tm lengkap terisi; mktime menormalkan tanggal yang meluap.
        unsafe {
            let mut tm: libc::tm = std::mem::zeroed();
            tm.tm_year = self.year - 1900; tm.tm_mon = self.month - 1; tm.tm_mday = self.day + days; tm.tm_hour = hour; tm.tm_isdst = -1;
            libc::mktime(&mut tm) as i64 * 1000
        }
    }
    pub fn date(&self) -> String { format!("{:04}-{:02}-{:02}", self.year, self.month, self.day) }
    pub fn zone(&self) -> String {
        let m = self.offset.abs() / 60;
        format!("UTC{}{:02}:{:02}", if self.offset < 0 { '-' } else { '+' }, m / 60, m % 60)
    }
    pub fn full(&self) -> String {
        let day = ["Senin", "Selasa", "Rabu", "Kamis", "Jumat", "Sabtu", "Minggu"][(self.weekday - 1) as usize];
        format!("{day}, {} {:02}:{:02} {}", self.date(), self.hour, self.minute, self.zone())
    }
}

pub fn hex(b: &[u8]) -> String { b.iter().map(|x| format!("{x:02x}")).collect() }
pub fn random_hex(bytes: usize) -> String {
    use std::io::Read;
    let mut b = vec![0u8; bytes];
    std::fs::File::open("/dev/urandom").and_then(|mut f| f.read_exact(&mut b)).expect("sumber acak sistem");
    hex(&b)
}
pub fn take(s: &str, n: usize) -> String { s.chars().take(n).collect() }
pub fn tail(s: &str, n: usize) -> String { let c = s.chars().count(); s.chars().skip(c.saturating_sub(n)).collect() }

/// Struktur jawaban AI beserta JSON Schema-nya, diturunkan dari satu definisi supaya keduanya tidak bisa berbeda.
pub trait Shape { fn schema() -> Value; }
impl Shape for String { fn schema() -> Value { json!({"type": "string"}) } }
impl Shape for i64 { fn schema() -> Value { json!({"type": "integer"}) } }
impl Shape for bool { fn schema() -> Value { json!({"type": "boolean"}) } }
impl<T: Shape> Shape for Option<T> { fn schema() -> Value { T::schema() } }
impl<T: Shape> Shape for Vec<T> { fn schema() -> Value { json!({"type": "array", "items": T::schema()}) } }

pub fn camel(s: &str) -> String {
    let mut up = false;
    s.trim_start_matches("r#").chars().filter_map(|c| if c == '_' { up = true; None } else if up { up = false; Some(c.to_ascii_uppercase()) } else { Some(c) }).collect()
}

#[macro_export]
macro_rules! shape {
    ($($(#[$m:meta])* $name:ident { $($(#[$f:meta])* $field:ident : $t:ty),* $(,)? })*) => { $(
        $(#[$m])* #[derive(Debug, Clone, PartialEq, serde::Serialize, serde::Deserialize)] #[serde(rename_all = "camelCase")]
        pub struct $name { $($(#[$f])* pub $field: $t),* }
        impl $crate::base::Shape for $name {
            fn schema() -> serde_json::Value {
                let mut p = serde_json::Map::new();
                $(p.insert($crate::base::camel(stringify!($field)), <$t as $crate::base::Shape>::schema());)*
                let names: Vec<String> = p.keys().cloned().collect();
                serde_json::json!({"type": "object", "properties": p, "required": names, "additionalProperties": false})
            }
        }
    )* };
}

/// Enum yang namanya di JSON sama dengan nama variannya, dengan label untuk manusia.
#[macro_export]
macro_rules! names {
    ($($(#[$m:meta])* $name:ident { $($(#[$vm:meta])* $v:ident $(= $label:expr)?),* $(,)? })*) => { $(
        #[allow(non_camel_case_types, clippy::upper_case_acronyms)] $(#[$m])*
        #[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Hash, serde::Serialize, serde::Deserialize)]
        pub enum $name { $($(#[$vm])* $v),* }
        impl $name {
            pub const ALL: &'static [$name] = &[$($name::$v),*];
            pub fn name(self) -> &'static str { match self { $($name::$v => stringify!($v)),* } }
            #[allow(unused_mut, unused_assignments)]
            pub fn label(self) -> &'static str { match self { $($name::$v => { let mut l = stringify!($v); $(l = $label;)? l }),* } }
        }
        impl $crate::base::Shape for $name {
            fn schema() -> serde_json::Value { serde_json::json!({"type": "string", "enum": [$(stringify!($v)),*]}) }
        }
    )* };
}
