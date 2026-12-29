//! Pintu ke Kotlin. Semua data lewat sebagai JSON; panik di Rust menjadi pesan galat, bukan menjatuhkan aplikasi.
use crate::app::{App, Setup};
use crate::anime::Studio2D;
use crate::base::*;
use crate::film::Host;
use crate::mesh;
use crate::model::{Action, Effect, Prop, Setting3D};
use crate::office::Office;
use jni::objects::{JByteBuffer, GlobalRef, JByteArray, JClass, JFloatArray, JObject, JString, JValue};
use jni::sys::{jboolean, jbooleanArray, jbyteArray, jfloat, jfloatArray, jint, jlong, jstring};
use jni::{JNIEnv, JavaVM};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicI64, Ordering};
use std::sync::{Arc, LazyLock, Mutex, RwLock};

struct Bridge { vm: JavaVM, host: GlobalRef }
impl Host for Bridge {
    fn on(&self, cmd: &str, arg: Value) -> Res<Value> {
        let mut env = self.vm.attach_current_thread().map_err(|e| fail(e.to_string()))?;
        let said = env.with_local_frame(8, |env| -> jni::errors::Result<String> {
            let (c, a) = (env.new_string(cmd)?, env.new_string(arg.to_string())?);
            let r = env.call_method(&self.host, "on", "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", &[JValue::Object(&c), JValue::Object(&a)])?.l()?;
            let text: String = env.get_string(&JString::from(r))?.into();
            Ok(text)
        });
        // Kotlin menangkap galatnya sendiri; pengecualian yang tetap lolos dibersihkan supaya panggilan berikutnya tidak rusak.
        let said = said.map_err(|e| { let _ = env.exception_clear(); fail(format!("Android: {e}")) })?;
        let v: Value = serde_json::from_str(&said)?;
        match v["error"].text() { Some(e) => Err(fail(e)), None => Ok(v["ok"].clone()) }
    }
}

/// Isi di balik nomor yang dipegang Kotlin; nomor yang sudah ditutup hanya menghasilkan galat.
struct Shelf<T>(RwLock<HashMap<i64, Arc<T>>>, AtomicI64);
impl<T> Shelf<T> {
    fn new() -> Self { Shelf(RwLock::new(HashMap::new()), AtomicI64::new(1)) }
    fn put(&self, v: T) -> i64 { let id = self.1.fetch_add(1, Ordering::Relaxed); self.0.write().unwrap().insert(id, Arc::new(v)); id }
    fn get(&self, id: i64) -> Option<Arc<T>> { self.0.read().unwrap().get(&id).cloned() }
    fn remove(&self, id: i64) { self.0.write().unwrap().remove(&id); }
}
static APPS: LazyLock<Shelf<App>> = LazyLock::new(Shelf::new);
static REELS: LazyLock<Shelf<Studio2D>> = LazyLock::new(Shelf::new);
static OFFICES: LazyLock<Shelf<Mutex<Office>>> = LazyLock::new(Shelf::new);

fn text(env: &mut JNIEnv, s: &JString) -> String { env.get_string(s).map(Into::into).unwrap_or_default() }
fn safe<T>(f: impl FnOnce() -> Res<T>) -> Res<T> {
    catch_unwind(AssertUnwindSafe(f)).unwrap_or_else(|p| Err(fail(format!("Galat di inti: {}", p.downcast_ref::<String>().cloned().or(p.downcast_ref::<&str>().map(|s| s.to_string())).unwrap_or_default()))))
}
fn throw<T>(env: &mut JNIEnv, r: Res<T>, none: T) -> T { r.unwrap_or_else(|e| { let _ = env.throw_new("java/lang/IllegalStateException", e.text); none }) }

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_open(mut env: JNIEnv, _: JClass, setup: JString, host: JObject) -> jlong {
    let setup = text(&mut env, &setup);
    let r = safe(|| {
        let bad = |e: jni::errors::Error| fail(e.to_string());
        let bridge = Bridge { vm: env.get_java_vm().map_err(bad)?, host: env.new_global_ref(host).map_err(bad)? };
        Ok(APPS.put(App::open(serde_json::from_str::<Setup>(&setup)?, Arc::new(bridge))))
    });
    throw(&mut env, r, 0)
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_call(mut env: JNIEnv, _: JClass, app: jlong, cmd: JString, arg: JString) -> jstring {
    let (cmd, arg) = (text(&mut env, &cmd), text(&mut env, &arg));
    let r = safe(|| APPS.get(app).ok_or_else(|| fail("Inti belum dibuka"))?.call(&cmd, &serde_json::from_str(&arg)?));
    let out = match r { Ok(v) => json!({"ok": v}), Err(e) => json!({"error": e.text}) };
    env.new_string(out.to_string()).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

fn bytes(env: &mut JNIEnv, r: Res<Vec<u8>>) -> jbyteArray {
    let b = throw(env, r, vec![]);
    if env.exception_check().unwrap_or(true) { return std::ptr::null_mut() }
    env.byte_array_from_slice(&b).map(|a| a.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_mesh(mut env: JNIEnv, _: JClass, name: JString, a: jint, b: jint) -> jbyteArray {
    let name = text(&mut env, &name);
    let r = safe(|| Ok(match name.as_str() {
        n if n.starts_with("place:") => crate::place::place(*Setting3D::ALL.iter().find(|s| s.name() == &n[6..]).ok_or_else(|| fail(format!("Tempat {n} tidak dikenal")))?, a as u32 & 0xFF_FFFF, b as u32),
        "light" => crate::place::light(a as u32, b as u32),
        "quad" => mesh::textured(a != 0),
        "fitting" => crate::ship::fitting(a != 0, b as u32 & 0xFF_FFFF),
        n if n.starts_with("ray:") => mesh::ray(&n[4..], a as u32 & 0xFF_FFFF),
        n if n.starts_with("bit:") => { let (e, file) = n[4..].split_once('|').unwrap_or((&n[4..], "")); mesh::bit(*Effect::ALL.iter().find(|x| x.name() == e).ok_or_else(|| fail(format!("Partikel {n} tidak dikenal")))?, file) }
        // Cincin cahaya yang melebar saat adegan baru datang.
        "halo" => { let mut m = mesh::Mesh::new(); m.at(0.0, 0.0, 0.0).ring(mesh::glow(a as u32 & 0xFF_FFFF), 1.0, 0.018); m.glb() }
        n if n.starts_with("split:") => mesh::shape(*Prop::ALL.iter().find(|p| p.name() == &n[6..]).ok_or_else(|| fail(format!("Properti {n} tidak dikenal")))?).apart(),
        n => mesh::prop(*Prop::ALL.iter().find(|p| p.name() == n).ok_or_else(|| fail(format!("Properti {n} tidak dikenal")))?),
    }));
    bytes(&mut env, r)
}

/// Koreografi satu gambar; lihat core/src/motion.rs. [what] 0: gerak benda, 1: bagian-bagiannya, 2: perpindahan kamera. [v] angkanya, dengan urutan seperti di Stage3D.kt.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_motion(mut env: JNIEnv, _: JClass, what: jint, action: JString, v: JFloatArray) -> jfloatArray {
    use crate::motion::{act, parts, split, travel, Body};
    let action = text(&mut env, &action); let mut x = vec![0f32; env.get_array_length(&v).unwrap_or(0) as usize]; let _ = env.get_float_array_region(&v, 0, &mut x);
    let r = safe(|| {
        let a = Action::ALL.iter().copied().find(|a| a.name() == action).unwrap_or_default(); let need = |n: usize| if x.len() >= n { Ok(()) } else { Err(fail("Data gerak kurang")) };
        Ok(match what {
            0 => { need(11)?; let p = act(a, &Body { t: x[0], seconds: x[1], index: x[2] as u32, rank: x[3], half: x[4], wide: x[5], lead: x[6], leads: x[7] > 0.0, floats: x[8] > 0.0, flat: x[9] > 0.0, last: x[10] > 0.0 }); vec![p.x, p.y, p.z, p.sx, p.sy, p.turn, p.roll, p.pitch] }
            1 => { need(3)?; let c: Vec<[f32; 3]> = x[3..].chunks_exact(3).map(|c| [c[0], c[1], c[2]]).collect(); parts(split(a, x[2] as u32, c.len()), x[0], x[1], &c).concat() }
            // Seluruh rombongan sekaligus: gerak benda utamanya, lebar panggungnya, lalu 13 angka per karakter.
            3 => { need(3)?; let n = x[0] as usize; let p = crate::model::Play::ALL.iter().copied().find(|p| p.name() == action).unwrap_or_default(); let h = crate::troupe::hero(p, n, x[1]);
                let mut v = vec![h[0], h[1], h[2], crate::troupe::wide(n)]; for i in 0..n { v.extend(crate::troupe::stand(p, i, n, x[1], x[2]).row()) } v }
            _ => { need(5)?; travel(x[0] as u32, x[1], x[2], x[3] > 0.0, x[4] > 0.0).to_vec() }
        })
    });
    floats(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_steady(mut env: JNIEnv, _: JClass, glb: JByteArray) -> jbyteArray {
    let b = env.convert_byte_array(&glb).unwrap_or_default();
    let r = safe(|| Ok(crate::rig::steady(&b).unwrap_or(b.clone())));
    bytes(&mut env, r)
}

/// Benda yang sama sebagai kartun 2D; lihat core/src/toon.rs. Berkas yang tidak didukung dikembalikan apa adanya.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_toon(mut env: JNIEnv, _: JClass, glb: JByteArray, wide: jfloat) -> jbyteArray {
    let b = env.convert_byte_array(&glb).unwrap_or_default();
    let r = safe(|| Ok(crate::toon::flat(&b, wide).unwrap_or(b.clone())));
    bytes(&mut env, r)
}

/// Film 2D: gambar-gambarnya disiapkan di belakang layar oleh semua inti prosesor; lihat core/src/anime.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_animeOpen(mut env: JNIEnv, _: JClass, reel: JString) -> jlong {
    let reel = text(&mut env, &reel); let r = safe(|| Ok(REELS.put(Studio2D::open(serde_json::from_str(&reel)?)))); throw(&mut env, r, 0)
}
/// Gambar berikutnya sebagai RGBA ke [page], ByteBuffer langsung yang muat satu gambar; false bila filmnya habis.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_animeNext(mut env: JNIEnv, _: JClass, id: jlong, page: JByteBuffer) -> jboolean {
    let at = env.get_direct_buffer_address(&page).and_then(|p| Ok((p, env.get_direct_buffer_capacity(&page)?)));
    let r = safe(|| {
        let (p, n) = at.map_err(|e| fail(e.to_string()))?; let reel = REELS.get(id).ok_or_else(|| fail("Film sudah ditutup"))?;
        // SAFETY: alamat dan panjangnya dari JVM; penyangganya milik pemanggil yang menunggu sampai panggilan ini selesai.
        Ok(reel.next(unsafe { std::slice::from_raw_parts_mut(p, n) }))
    });
    throw(&mut env, r, false).into()
}
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_animeClose(_: JNIEnv, _: JClass, id: jlong) { REELS.remove(id) }

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeOpen(_: JNIEnv, _: JClass, people: jint, seed: jlong) -> jlong { OFFICES.put(Mutex::new(Office::new(people.max(0) as usize, seed as u64))) }

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officePart(mut env: JNIEnv, _: JClass, id: jlong, part: jint, accent: jint) -> jbyteArray {
    let r = safe(|| Ok(OFFICES.get(id).ok_or_else(|| fail("Kantor sudah ditutup"))?.lock().unwrap().part(part, accent as u32 & 0xFF_FFFF)));
    bytes(&mut env, r)
}

/// Dua angka pertama adalah setengah lebar dan setengah panjang ruangan, lalu sembilan angka per karyawan.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeStep(mut env: JNIEnv, _: JClass, id: jlong, dt: jfloat, busy: jbooleanArray) -> jfloatArray {
    // SAFETY: Kotlin selalu mengirim BooleanArray yang tidak null dan tetap hidup selama panggilan ini.
    let busy = unsafe { jni::objects::JBooleanArray::from_raw(busy) };
    let mut on = vec![0u8; env.get_array_length(&busy).unwrap_or(0) as usize];
    let _ = env.get_boolean_array_region(&busy, 0, &mut on);
    let on: Vec<bool> = on.iter().map(|b| *b != 0).collect();
    let r = safe(|| { let o = OFFICES.get(id).ok_or_else(|| fail("Kantor sudah ditutup"))?; let mut o = o.lock().unwrap(); o.step(dt, &on); let mut v = vec![o.half.0, o.half.1]; v.extend(o.frame()); Ok(v) });
    floats(&mut env, r)
}

fn floats(env: &mut JNIEnv, r: Res<Vec<f32>>) -> jfloatArray {
    let v = throw(env, r, vec![]);
    if env.exception_check().unwrap_or(true) { return std::ptr::null_mut() }
    let Ok(out) = env.new_float_array(v.len() as i32) else { return std::ptr::null_mut() };
    let _ = env.set_float_array_region(&out, 0, &v);
    out.into_raw()
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeScreens(mut env: JNIEnv, _: JClass, id: jlong) -> jfloatArray {
    let r = safe(|| Ok(OFFICES.get(id).ok_or_else(|| fail("Kantor sudah ditutup"))?.lock().unwrap().screens()));
    floats(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeTalk(env: JNIEnv, _: JClass, id: jlong, from: jint, to: jint, lines: JFloatArray, scold: jni::sys::jboolean) -> jint {
    let mut long = vec![0f32; env.get_array_length(&lines).unwrap_or(0) as usize];
    if env.get_float_array_region(&lines, 0, &mut long).is_err() { return 0 }
    OFFICES.get(id).filter(|_| from >= 0 && to >= 0).map_or(0, |o| o.lock().unwrap().talk(from as usize, to as usize, &long, scold != 0))
}

/// Ada tontonan di layar besar.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeFilm(_: JNIEnv, _: JClass, id: jlong, on: jni::sys::jboolean) {
    if let Some(o) = OFFICES.get(id) { o.lock().unwrap().film = on != 0 }
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeClose(_: JNIEnv, _: JClass, id: jlong) { OFFICES.remove(id) }

/// Karyawan ke-[who] bisa terbang, jadi perjalanan jauhnya ditempuh di udara.
/// Tujuh angka per benda milik pemilik; lihat Office::furnish.
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeFurnish(env: JNIEnv, _: JClass, id: jlong, v: jni::sys::jfloatArray) {
    // SAFETY: Kotlin selalu mengirim FloatArray yang tidak null dan tetap hidup selama panggilan ini.
    let v = unsafe { jni::objects::JFloatArray::from_raw(v) };
    let mut all = vec![0f32; env.get_array_length(&v).unwrap_or(0) as usize];
    let _ = env.get_float_array_region(&v, 0, &mut all);
    if let Some(o) = OFFICES.get(id) { o.lock().unwrap().furnish(&all) }
}
#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeStuff(mut env: JNIEnv, _: JClass, id: jlong) -> jfloatArray {
    let r = safe(|| Ok(OFFICES.get(id).ok_or_else(|| fail("Kantor sudah ditutup"))?.lock().unwrap().stuff()));
    floats(&mut env, r)
}

#[no_mangle]
pub extern "system" fn Java_id_studio3d_app_core_Native_officeWings(_: JNIEnv, _: JClass, id: jlong, who: jint, on: jni::sys::jboolean) {
    if let Some(o) = OFFICES.get(id) { o.lock().unwrap().wings(who as usize, on != 0) }
}
