import java.net.URI
import java.security.MessageDigest
import javax.inject.Inject
import org.tukaani.xz.XZInputStream

buildscript { dependencies { classpath("org.tukaani:xz:1.10") } }

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Maskot RobotExpressive (Tomás Laulhé, CC0 1.0) diambil dari GitHub pada commit yang dipatok.
abstract class FetchRobot : DefaultTask() {
    @get:OutputFile abstract val target: RegularFileProperty
    @get:Input abstract val url: Property<String>
    @get:Input abstract val sha256: Property<String>

    private fun digest(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @TaskAction fun run() {
        val file = target.get().asFile
        if (file.exists() && digest(file.readBytes()) == sha256.get()) return
        val bytes = URI(url.get()).toURL().readBytes()
        check(digest(bytes) == sha256.get()) { "Checksum robot.glb tidak cocok" }
        file.parentFile.mkdirs()
        file.writeBytes(bytes)
    }
}

val fetchRobot by tasks.registering(FetchRobot::class) {
    target.set(layout.projectDirectory.file("src/main/assets/robot.glb"))
    url.set(
        "https://raw.githubusercontent.com/mrdoob/three.js/0fe7e6bb91025073059da5e532e569a2e0f377a0" +
            "/examples/models/gltf/RobotExpressive/RobotExpressive.glb",
    )
    sha256.set("047f5e5fb3bb6d378bd1df16ca6137f2a596c99b3a1b5690b4020c05aaf6f319")
}

// PRoot (GPL-2.0) dan pustakanya, biner resmi Termux. Android hanya mengizinkan eksekusi berkas dari folder
// pustaka native, jadi programnya dikemas dengan nama lib*.so. Sumbernya: github.com/termux/termux-packages.
abstract class FetchProot @Inject constructor(private val archives: ArchiveOperations, private val files: FileSystemOperations) : DefaultTask() {
    @get:OutputDirectory abstract val target: DirectoryProperty
    @get:Input abstract val packages: MapProperty<String, String>

    @TaskAction fun run() {
        val out = target.get().asFile
        files.delete { delete(out) }
        for ((path, sha256) in packages.get()) {
            val bytes = URI("https://packages.termux.dev/apt/termux-main/pool/main/$path").toURL().readBytes()
            val sum = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(sum == sha256) { "Checksum $path tidak cocok" }
            // Berkas .deb adalah arsip ar: kepala 60 byte per anggota, isinya ada di data.tar.xz.
            var at = 8
            while (at < bytes.size) {
                val member = String(bytes, at, 16).trim().trimEnd('/')
                val size = String(bytes, at + 48, 10).trim().toInt()
                if (member == "data.tar.xz") {
                    val tar = File(temporaryDir, path.substringAfterLast("/").replace(".deb", ".tar"))
                    XZInputStream(bytes.inputStream(at + 60, size)).use { x -> tar.outputStream().use(x::copyTo) }
                    val abi = File(out, if ("aarch64" in path) "arm64-v8a" else "x86_64").apply { mkdirs() }
                    archives.tarTree(tar).visit {
                        if (isDirectory) return@visit
                        val lib = when {
                            relativePath.pathString.endsWith("usr/bin/proot") -> "libproot.so"
                            relativePath.pathString.endsWith("libexec/proot/loader") -> "libproot-loader.so"
                            name.startsWith("libtalloc.so.2.") -> "libtalloc.so"
                            name == "libandroid-shmem.so" -> name
                            else -> null
                        }
                        if (lib != null) copyTo(File(abi, lib))
                    }
                }
                at += 60 + size + size % 2
            }
        }
    }
}

val fetchProot by tasks.registering(FetchProot::class) {
    target.set(layout.projectDirectory.dir("src/main/jniLibs"))
    packages.putAll(
        mapOf(
            "p/proot/proot_5.1.107.105_aarch64.deb" to "da329490a50b9708d3be17357013cb3cd1c20b84c1849b51d437cb19ea2b1439",
            "p/proot/proot_5.1.107.105_x86_64.deb" to "34ffe5451db21351365202c4932b0713d668628c34aad4a04046fe2dacc9e388",
            "libt/libtalloc/libtalloc_2.6.0_aarch64.deb" to "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d",
            "libt/libtalloc/libtalloc_2.6.0_x86_64.deb" to "55769ac31bb6ff4ac4ef3df9e12d4d78a48ac788047d3b45581bdcf577c93fff",
            "liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb" to "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",
            "liba/libandroid-shmem/libandroid-shmem_0.7_x86_64.deb" to "ffa9e4c87467b158b148d0ff92dda796aa038276c2075af3269cdcdb06f25797",
        ),
    )
}
tasks.named("preBuild") { dependsOn(fetchRobot, fetchProot) }

android {
    namespace = "id.studio3d.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "id.studio3d.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "2.0.0"
    }
    buildTypes {
        // Ditandatangani kunci debug supaya bisa langsung dipasang; ganti dengan keystore sendiri untuk Play Store.
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    // x86_64 hanya untuk emulator (build debug), jadi APK rilis tetap kecil.
    buildTypes.named("release") { ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    androidResources { noCompress += "glb" }
    packaging {
        // Diekstrak saat pemasangan supaya PRoot bisa dijalankan sebagai program.
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libproot*.so" }
        resources.excludes += listOf("META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE*,NOTICE*,INDEX.LIST}")
    }
    testOptions { unitTests { isReturnDefaultValues = true; isIncludeAndroidResources = true } }
    lint { checkReleaseBuilds = false }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.media3:media3-transformer:1.8.0")
    implementation("androidx.media3:media3-effect:1.8.0")
    implementation("com.google.android.filament:filament-android:1.66.0")
    implementation("com.google.android.filament:gltfio-android:1.66.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
