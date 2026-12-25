# Dipanggil dari kode native, jadi namanya harus tetap.
-keep class id.studio3d.app.core.Native { *; }
-keepclassmembers class id.studio3d.app.core.Core { public java.lang.String on(java.lang.String, java.lang.String); }
-keep class com.google.android.filament.** { *; }
