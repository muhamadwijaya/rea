# kotlinx.serialization: pertahankan serializer model data.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class com.sharx.code.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.sharx.code.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.sharx.code.**$$serializer { *; }

# WorkManager membuat worker lewat refleksi.
-keep class com.sharx.code.backend.sync.LibraryUpdateWorker { <init>(...); }
