import java.net.URI
import java.security.MessageDigest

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
tasks.named("preBuild") { dependsOn(fetchRobot) }

android {
    namespace = "id.studio3d.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "id.studio3d.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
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
    packaging { resources.excludes += listOf("META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,LICENSE*,NOTICE*,INDEX.LIST}") }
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
    implementation("com.anthropic:anthropic-java:3.24.0")
    implementation("com.google.android.filament:filament-android:1.66.0")
    implementation("com.google.android.filament:gltfio-android:1.66.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}
