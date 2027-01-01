'use strict';
// Satu juru gambar: menggambar film yang sama di inti prosesornya sendiri, lalu mengirim gambarnya sebagai JPEG.
onmessage = async ({ data }) => {
  try {
    if (data.start) { self.photo = data.photo; importScripts('data.js', 'kit.js'); if (DATA.solid) importScripts('three.js', 'ruang.js'); importScripts('film.js'); postMessage({ ready: true }); return; }
    frame(data.at); const wrong = Film.errors.find(e => !/^(at|sound)/.test(e)); if (wrong) throw wrong;
    const blob = await canvas.convertToBlob({ type: 'image/jpeg', quality: data.quality });
    postMessage({ n: data.n, url: new FileReaderSync().readAsDataURL(blob) });
  } catch (e) { postMessage({ fail: String(e && e.message || e) }); }
};
