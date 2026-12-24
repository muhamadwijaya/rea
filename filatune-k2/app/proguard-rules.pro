# Tanpa refleksi atau serialisasi berbasis refleksi; aturan bawaan R8 plus aturan konsumen OkHttp/coroutines sudah cukup.

# Jembatan JavaScript halaman kamera WebRTC (nama metode dipanggil dari JS).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Credential Manager (login Google) memuat penyedia Play Services lewat refleksi.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
