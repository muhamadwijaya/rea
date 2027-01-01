import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.GZIPInputStream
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

// Three.js (MIT) untuk film 3D, paket resmi npm. Versi ini yang terakhir menyediakan satu berkas CommonJS utuh;
// dibungkus supaya bisa dimuat sebagai skrip biasa, di halaman maupun di juru gambar. Pemberitahuan lisensinya ikut di dalam berkasnya.
abstract class FetchThree : DefaultTask() {
    @get:OutputFile abstract val target: RegularFileProperty
    @get:Input abstract val version: Property<String>
    @get:Input abstract val sha256: Property<String>
    @get:Internal abstract val saved: DirectoryProperty

    @TaskAction fun run() {
        val name = "three-${version.get()}.tgz"; val copy = saved.get().asFile.resolve(name)
        val bytes = if (copy.exists()) copy.readBytes() else URI("https://registry.npmjs.org/three/-/$name").toURL().readBytes()
        check(MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == sha256.get()) { "Checksum $name tidak cocok" }
        val tar = GZIPInputStream(bytes.inputStream()).readBytes(); var at = 0; var code: String? = null
        while (at + 512 <= tar.size && tar[at] != 0.toByte()) {
            fun field(from: Int, size: Int) = String(tar, at + from, size, Charsets.US_ASCII).substringBefore('\u0000').trim()
            val size = field(124, 12).toInt(8)
            if (field(0, 100) == "package/build/three.cjs") { code = String(tar, at + 512, size, Charsets.UTF_8); break }
            at += 512 + (size + 511) / 512 * 512
        }
        val out = target.get().asFile; out.parentFile.mkdirs()
        out.writeText("const THREE = (() => { const exports = {};\n" + checkNotNull(code) { "three.cjs tidak ada di $name" } + "\nreturn exports; })();\n")
    }
}

val fetchThree by tasks.registering(FetchThree::class) {
    target.set(layout.projectDirectory.file("src/main/assets/three.js"))
    saved.set(rootProject.layout.projectDirectory.dir("unduhan"))
    version.set("0.170.0")
    sha256.set("4a608a355dcaba72e0e5383cdc814303f5b6060b43c238cdf6932dceb699238d")
}

// PRoot (GPL-2.0) dan pustakanya, biner resmi Termux. Android hanya mengizinkan eksekusi berkas dari folder
// pustaka native, jadi programnya dikemas dengan nama lib*.so. Sumbernya: github.com/termux/termux-packages.
abstract class FetchProot @Inject constructor(private val archives: ArchiveOperations, private val files: FileSystemOperations) : DefaultTask() {
    @get:OutputDirectory abstract val target: DirectoryProperty
    @get:Input abstract val packages: MapProperty<String, String>
    /** Salinan unduhan milik pemilik; dipakai lebih dulu karena Termux menghapus versi lama dari servernya. */
    @get:Internal abstract val saved: DirectoryProperty

    @TaskAction fun run() {
        val out = target.get().asFile
        files.delete { delete(out) }
        for ((path, sha256) in packages.get()) {
            val bytes = saved.file(path.substringAfterLast("/")).get().asFile.takeIf { it.exists() }?.readBytes()
                ?: URI("https://packages.termux.dev/apt/termux-main/pool/main/$path").toURL().readBytes()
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
    saved.set(rootProject.layout.projectDirectory.dir("unduhan"))
    packages.putAll(
        mapOf(
            "p/proot/proot_5.1.107.106_aarch64.deb" to "0ac16044ed235e085e9f18ad834ae96220ef46d60a81449b60a65aa18de7c5fa",
            "p/proot/proot_5.1.107.106_x86_64.deb" to "e7d830fac451b3af5de9b86fb1aa593d6b63cd3c31794b794342f80347e60dfc",
            "libt/libtalloc/libtalloc_2.6.0_aarch64.deb" to "9e1a28ccd53d96cf3f45ee51275f006f642cada4ee551dc38a1a96d4978d753d",
            "libt/libtalloc/libtalloc_2.6.0_x86_64.deb" to "55769ac31bb6ff4ac4ef3df9e12d4d78a48ac788047d3b45581bdcf577c93fff",
            "liba/libandroid-shmem/libandroid-shmem_0.7_aarch64.deb" to "0da3a24d558b93c92bcf8d611e0826a99ff96e396b148e6cdf33b47c47c57ff6",
            "liba/libandroid-shmem/libandroid-shmem_0.7_x86_64.deb" to "ffa9e4c87467b158b148d0ff92dda796aa038276c2075af3269cdcdb06f25797",
        ),
    )
}

// Inti Rust (folder core/) dikompilasi dengan clang dari NDK. arm64 untuk ponsel, x86_64 untuk emulator, "host" untuk uji unit.
abstract class BuildCore @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val crate: DirectoryProperty
    @get:Internal abstract val ndk: DirectoryProperty
    @get:Input abstract val abis: ListProperty<String>
    @get:OutputDirectory abstract val target: DirectoryProperty

    @TaskAction fun run() {
        val bin = ndk.get().asFile.resolve("toolchains/llvm/prebuilt").listFiles().orEmpty().firstOrNull()?.resolve("bin")
        for (abi in abis.get()) {
            val arch = if (abi == "arm64-v8a") "aarch64" else "x86_64"
            val triple = "$arch-linux-android"
            exec.exec {
                workingDir(crate)
                commandLine(listOf("cargo", "build", "--locked") + if (abi == "host") emptyList() else listOf("--release", "--target", triple))
                if (abi != "host") {
                    checkNotNull(bin) { "NDK tidak ditemukan. Pasang lewat SDK Manager atau isi ndkPath di build.gradle.kts" }
                    val clang = "$bin/${triple}26-clang"
                    environment("CC_${arch}_linux_android", clang)
                    environment("AR_${arch}_linux_android", "$bin/llvm-ar")
                    environment("CARGO_TARGET_${arch.uppercase()}_LINUX_ANDROID_LINKER", clang)
                }
            }
            val built = crate.get().asFile.resolve(if (abi == "host") "target/debug" else "target/$triple/release")
            val name = System.mapLibraryName("studio").takeIf { abi == "host" } ?: "libstudio.so"
            built.resolve(name).copyTo(target.get().asFile.resolve("$abi/$name"), overwrite = true)
        }
    }
}

val rust = layout.projectDirectory.dir("../core")
fun coreTask(name: String, vararg list: String) = tasks.register<BuildCore>(name) {
    sources.from(fileTree(rust) { exclude("target") })
    crate.set(rust)
    ndk.set(androidComponents.sdkComponents.ndkDirectory)
    abis.set(list.toList())
    target.set(layout.buildDirectory.dir("rust/$name"))
}
// -PuntukEmulator: rilis x86_64 untuk diuji di emulator.
val forEmulator = providers.gradleProperty("untukEmulator").isPresent
val coreForPhone = coreTask("coreForPhone", "arm64-v8a")
val coreForEmulator = coreTask("coreForEmulator", "x86_64")
val coreForTests = coreTask("coreForTests", "host")
androidComponents.onVariants { v ->
    v.sources.jniLibs?.addGeneratedSourceDirectory(coreForPhone) { it.target }
    if (v.buildType == "debug" || forEmulator) v.sources.jniLibs?.addGeneratedSourceDirectory(coreForEmulator) { it.target }
}
tasks.withType<Test>().configureEach {
    dependsOn(coreForTests)
    systemProperty("java.library.path", layout.buildDirectory.dir("rust/coreForTests/host").get().asFile.path)
}
tasks.named("preBuild") { dependsOn(fetchRobot, fetchProot, fetchThree) }

android {
    namespace = "id.studio3d.app"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "id.studio3d.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 35
        versionName = "5.5.0"
    }
    // Kunci rilis ada di folder kunci/, yang tidak pernah masuk Git. Pembaruan hanya bisa dipasang menimpa bila kuncinya sama.
    val own = rootProject.file("kunci/kunci.properties").takeIf { it.exists() }?.let { f -> Properties().apply { f.inputStream().use(::load) } }
    if (own != null) signingConfigs.create("own") {
        storeFile = rootProject.file("kunci/" + own.getProperty("berkas")); storePassword = own.getProperty("sandi")
        keyAlias = own.getProperty("alias"); keyPassword = own.getProperty("sandi")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs.getByName("debug")
        }
    }
    // Rilis hanya untuk ponsel 64-bit; emulator memakai build debug.
    buildTypes.named("release") { ndk { abiFilters += if (forEmulator) "x86_64" else "arm64-v8a" } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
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
    implementation("androidx.webkit:webkit:1.14.0")
    implementation("androidx.media3:media3-transformer:1.8.0")
    implementation("androidx.media3:media3-effect:1.8.0")
    implementation("com.google.android.filament:filament-android:1.66.0")
    implementation("com.google.android.filament:gltfio-android:1.66.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
