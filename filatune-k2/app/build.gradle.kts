import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipInputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Optional: tanda tangan rilis memakai keystore sendiri (keystore.properties tidak di-commit).
val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

/**
 * Akun Google (login Gmail, sinkron riwayat, live dari HP lain) memakai proyek Firebase milik pemilik aplikasi:
 * google-services.json dari -PfirebaseConfig=<path> atau app/google-services.json (tidak di-commit). Hanya nilai
 * yang dipakai yang dibaca ke BuildConfig; tanpa file ini fitur akun tampil sebagai "belum disiapkan".
 */
val firebaseConfig: Map<String, String> = run {
    val f = file((findProperty("firebaseConfig") as String?) ?: "google-services.json")
    if (!f.isFile) return@run emptyMap()
    @Suppress("UNCHECKED_CAST")
    fun obj(v: Any?) = v as? Map<String, Any?> ?: emptyMap()
    @Suppress("UNCHECKED_CAST")
    fun arr(v: Any?) = (v as? List<Any?>).orEmpty().map { obj(it) }
    val root = obj(groovy.json.JsonSlurper().parse(f))
    val project = obj(root["project_info"])
    val client = arr(root["client"]).firstOrNull { obj(obj(it["client_info"])["android_client_info"])["package_name"] == "com.filatune.k2" }
        ?: throw GradleException("${f.name} tidak berisi aplikasi Android com.filatune.k2")
    val oauth = arr(client["oauth_client"]) + arr(obj(obj(client["services"])["appinvite_service"])["other_platform_oauth_client"])
    val web = oauth.firstOrNull { (it["client_type"] as? Number)?.toInt() == 3 }?.get("client_id") as String?
        ?: throw GradleException("${f.name} belum berisi web client: aktifkan login Google di Firebase Authentication, lalu unduh ulang file ini")
    mapOf(
        "FIREBASE_APP_ID" to obj(client["client_info"])["mobilesdk_app_id"] as String,
        "FIREBASE_API_KEY" to arr(client["api_key"]).first()["current_key"] as String,
        "FIREBASE_PROJECT_ID" to project["project_id"] as String,
        "FIREBASE_SENDER_ID" to project["project_number"] as String,
        "GOOGLE_WEB_CLIENT_ID" to web,
    )
}

android {
    namespace = "com.filatune.k2"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.filatune.k2"
        minSdk = 26
        targetSdk = 36
        versionCode = 40
        versionName = "2.11.1"
        for (key in listOf("FIREBASE_APP_ID", "FIREBASE_API_KEY", "FIREBASE_PROJECT_ID", "FIREBASE_SENDER_ID", "GOOGLE_WEB_CLIENT_ID")) {
            buildConfigField("String", key, "\"${firebaseConfig[key].orEmpty()}\"")
        }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Tanpa keystore.properties, APK rilis ditandatangani dengan kunci debug agar bisa langsung dipasang.
            signingConfig = if (keystoreProps.isNotEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    // Robolectric memakai resource dan manifest hasil merge.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

/**
 * Build web SolidCraft (tab Desain 3D offline) untuk aset APK rilis: setiap file diperiksa ukuran & SHA-256-nya
 * terhadap third_party/solidcraft/solidcraft-web.lock.json. Sumber: -PsolidcraftWebDir (folder lokal), lalu ZIP
 * rilis resmi, lalu mirror situs resmi. WASM-nya ±257 MB sehingga tidak disimpan di Git.
 */
abstract class FetchSolidcraftWeb : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val lockFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val licenseFiles: ConfigurableFileCollection

    @get:Input
    @get:Optional
    abstract val localDir: Property<String>

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private class Entry(val file: String, val sha256: String, val size: Long)

    @TaskAction
    fun fetch() {
        @Suppress("UNCHECKED_CAST")
        val lock = groovy.json.JsonSlurper().parse(lockFile.get().asFile) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val entries = (lock["files"] as List<Map<String, Any?>>).map {
            Entry(it["file"] as String, (it["sha256"] as String).lowercase(), (it["size"] as Number).toLong())
        }
        entries.forEach { e ->
            require(e.file.split('/').none { it.isEmpty() || it == "." || it == ".." || it.contains('\\') }) { "Path tidak valid di lock: ${e.file}" }
        }
        val out = outputDir.get().asFile.resolve("solidcraft")
        out.deleteRecursively()
        out.mkdirs()

        val local = localDir.orNull
        if (local != null) {
            // Folder yang dipilih pemanggil wajib cocok; tidak diam-diam diganti unduhan.
            entries.forEach { e -> File(local, e.file).inputStream().use { copyVerified(it, e, out) } }
        } else {
            val failures = mutableListOf<String>()
            val ok = tryFrom("ZIP rilis", failures) { fromZip(lock, entries, out) } ||
                tryFrom("mirror", failures) { fromMirror(lock["mirror"] as String, entries, out) }
            if (!ok) {
                throw GradleException(
                    "Build web SolidCraft tidak bisa diambil (${failures.joinToString("; ")}). " +
                        "Berikan folder build-nya dengan -PsolidcraftWebDir=/path, lihat third_party/solidcraft/README.md.",
                )
            }
        }
        val manifest = linkedMapOf(
            "version" to lock["build"],
            "files" to entries.map { linkedMapOf("file" to it.file, "sha256" to it.sha256, "size" to it.size) },
        )
        out.resolve("build.json").writeText(groovy.json.JsonOutput.toJson(manifest))
        val licenses = out.resolve("LICENSES").apply { mkdirs() }
        licenseFiles.files.forEach { it.copyTo(licenses.resolve(it.name), overwrite = true) }
    }

    private fun tryFrom(label: String, failures: MutableList<String>, block: () -> Unit): Boolean = try {
        block()
        logger.lifecycle("SolidCraft web diambil dari $label")
        true
    } catch (e: Exception) {
        failures += "$label: ${e.message}"
        logger.warn("SolidCraft web dari $label gagal: ${e.message}")
        false
    }

    private fun open(url: String) = (URI(url).toURL().openConnection() as HttpURLConnection).apply {
        connectTimeout = 30_000
        readTimeout = 120_000
        instanceFollowRedirects = true
        if (responseCode != 200) throw IOException("HTTP $responseCode untuk $url")
    }.inputStream

    private fun fromZip(lock: Map<String, Any?>, entries: List<Entry>, out: File) {
        @Suppress("UNCHECKED_CAST")
        val archive = lock["archive"] as Map<String, Any?>
        val root = archive["root"] as String
        val zip = temporaryDir.resolve("solidcraft-web.zip")
        try {
            open(archive["url"] as String).use { input -> zip.outputStream().use { input.copyTo(it) } }
            val wanted = entries.associateBy { root + it.file }
            val seen = mutableSetOf<String>()
            ZipInputStream(zip.inputStream().buffered()).use { z ->
                generateSequence { z.nextEntry }.forEach { ze ->
                    val e = wanted[ze.name]
                    if (e != null && !ze.isDirectory) { copyVerified(z, e, out); seen += e.file }
                }
            }
            val missing = entries.map { it.file } - seen
            if (missing.isNotEmpty()) throw IOException("ZIP tidak berisi ${missing.joinToString()}")
        } finally {
            zip.delete()
        }
    }

    private fun fromMirror(base: String, entries: List<Entry>, out: File) {
        entries.forEach { e -> open(base + e.file).use { copyVerified(it, e, out) } }
    }

    private fun copyVerified(input: InputStream, e: Entry, out: File) {
        val target = out.resolve(e.file)
        target.parentFile.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        target.outputStream().use { o ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
                o.write(buf, 0, n)
                size += n
            }
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        if (size != e.size || sha != e.sha256) {
            target.delete()
            throw IOException("${e.file}: ukuran/SHA-256 tidak cocok dengan lock ($size B, $sha)")
        }
    }
}

val solidcraftDir = rootProject.layout.projectDirectory.dir("third_party/solidcraft")
val fetchSolidcraftWeb = tasks.register<FetchSolidcraftWeb>("fetchSolidcraftWeb") {
    lockFile.set(solidcraftDir.file("solidcraft-web.lock.json"))
    licenseFiles.from(solidcraftDir.asFileTree.matching { include("LICENSE-*", "NOTICE", "THIRD-PARTY-LICENSES.txt") })
    localDir.set(providers.gradleProperty("solidcraftWebDir"))
}

// Hanya APK rilis yang membawa SolidCraft (±90 MB terkompresi); build debug & uji memakai versi online.
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(fetchSolidcraftWeb, FetchSolidcraftWeb::outputDir)
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.core)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    // Slicer: offset & operasi boolean poligon (EPL 2.0 / EDL 1.0).
    implementation(libs.jts.core)
    // Sambungan LAN ke printer (HTTP + WebSocket).
    implementation(libs.okhttp)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play)
    implementation(libs.googleid)
    implementation(libs.play.services.auth)
    implementation(libs.kotlinx.coroutines.play.services)
    debugImplementation(libs.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
}
