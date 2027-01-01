import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
val pdfBoxUnitTestResources = layout.buildDirectory.dir("generated/unitTest/pdfbox-resources")
val extractPdfBoxUnitTestResources = tasks.register<Sync>("extractPdfBoxUnitTestResources") {
    from({
        configurations.getByName("debugRuntimeClasspath").files
            .filter { it.name.startsWith("pdfbox-android-") && it.extension == "aar" }
            .map { zipTree(it) }
    }) {
        include("assets/com/tom_roush/**")
        eachFile { path = path.removePrefix("assets/") }
        includeEmptyDirs = false
    }
    into(pdfBoxUnitTestResources)
}
val mobiFixtureAssets = layout.buildDirectory.dir("generated/androidTest/mobi-fixture")
abstract class GenerateMobiFixture : DefaultTask() {
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun generate() {
        val directory = outputDir.get().asFile.apply { mkdirs() }
        val text = "<html xmlns=\"http://www.w3.org/1999/xhtml\"><head><title>Axiom MOBI test</title></head><body><p>Axiom local MOBI fixture validates text MOBI conversion, search, cleanup, and DRM rejection.</p></body></html>"
        val title = "Axiom MOBI test"
        val titleBytes = title.toByteArray(Charsets.UTF_8) + byteArrayOf(0)
        val textBytes = text.toByteArray(Charsets.UTF_8)
        val record0Offset = 78 + 16 + 2
        val record0Size = 16 + 232 + titleBytes.size
        val record1Offset = record0Offset + record0Size
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        fun u16(value: Int) = out.writeShort(value)
        fun u32(value: Long) = out.writeInt(value.toInt())
        val pdbName = title.toByteArray(Charsets.US_ASCII).copyOf(32)
        out.write(pdbName)
        u16(0); u16(0); repeat(4) { u32(0) }
        u32(0); u32(0)
        out.write("BOOK".toByteArray(Charsets.US_ASCII))
        out.write("MOBI".toByteArray(Charsets.US_ASCII))
        u32(0); u32(0); u16(2)
        u32(record0Offset.toLong()); out.writeByte(0); out.write(byteArrayOf(0, 0, 0))
        u32(record1Offset.toLong()); out.writeByte(0); out.write(byteArrayOf(0, 0, 0))
        u16(0)
        u16(1); u16(0); u32(textBytes.size.toLong()); u16(1); u16(4096); u16(0); u16(0)
        out.write("MOBI".toByteArray(Charsets.US_ASCII)); u32(232); u32(2); u32(65001); u32(1); u32(6)
        out.write(ByteArray(40) { 0xff.toByte() })
        u32(0xffffffffL); u32((16 + 232).toLong()); u32(titleBytes.size.toLong()); u32(9); u32(0); u32(0); u32(6)
        u32(0xffffffffL); u32(0xffffffffL); u32(0); u32(0xffffffffL); u32(0); u32(0)
        out.write(ByteArray(32)); u32(0xffffffffL)
        u32(0xffffffffL); u32(0); u32(0); u32(0)
        out.write(ByteArray(8))
        u16(1); u16(1)
        u32(0); u32(0xffffffffL); u32(0); u32(0xffffffffL); u32(0); u32(0); u32(0)
        u32(0xffffffffL); u32(0); u32(0); u32(0); u16(0); u16(0); u32(0xffffffffL)
        check(bytes.size() == record0Offset + 16 + 232)
        out.write(titleBytes)
        check(bytes.size() == record1Offset)
        out.write(textBytes)
        out.flush()
        directory.resolve("axiom-self-authored.mobi").writeBytes(bytes.toByteArray())
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

val supportedAbis = listOf("arm64-v8a", "armeabi-v7a", "x86_64")
// Releases build one APK per architecture plus a universal APK; local builds keep a single app-debug.apk.
val splitApks = providers.gradleProperty("axiomSplitApks").orNull == "true"

android {
    namespace = "org.readera.openreadera"
    compileSdk = 37
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "org.readera.openreadera"
        minSdk = 24
        targetSdk = 35
        versionCode = 28
        versionName = "1.5.19"

        testInstrumentationRunner = if (providers.gradleProperty("axiomElevenProbe").orNull == "true")
            "org.readera.openreadera.ElevenProviderProbe" else "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                abiFilters += supportedAbis
                cppFlags += listOf("-std=c++17", "-fexceptions", "-frtti")
                arguments += listOf(
                    "-DANDROID_STL=c++_static",
                    "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
                )
            }
        }
        if (!splitApks) ndk { abiFilters += supportedAbis }
    }

    splits.abi {
        isEnable = splitApks
        reset()
        include(*supportedAbis.toTypedArray())
        isUniversalApk = true
    }


    // Keep Kotlin internal method names aligned when testing an installed release.
    if (providers.gradleProperty("axiomReleaseTests").orNull == "true") {
        testBuildType = "release"
        sourceSets.getByName("androidTest").kotlin.directories.add("src/debug/java")
    }

    // CI provides the release key; local builds fall back to the debug key.
    val releaseKeystore = providers.environmentVariable("AXIOM_KEYSTORE_FILE").orNull
    if (releaseKeystore != null) {
        signingConfigs.create("release") {
            storeFile = file(releaseKeystore)
            storePassword = providers.environmentVariable("AXIOM_KEYSTORE_PASSWORD").get()
            keyAlias = providers.environmentVariable("AXIOM_KEY_ALIAS").get()
            keyPassword = providers.environmentVariable("AXIOM_KEY_PASSWORD").get()
        }
    }

    buildTypes {
        release {
            testProguardFiles("test-proguard-rules.pro")
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    buildFeatures {
        compose = true
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
    sourceSets.getByName("test").resources.directories.add(pdfBoxUnitTestResources.get().asFile.path)
}
val copyMobiFixtureForAndroidTest = tasks.register<GenerateMobiFixture>("copyMobiFixtureForAndroidTest") {
    outputDir.set(mobiFixtureAssets)
}
androidComponents.onVariants { variant ->
    variant.androidTest?.sources?.assets?.addGeneratedSourceDirectory(
        copyMobiFixtureForAndroidTest, GenerateMobiFixture::outputDir
    )
}
tasks.configureEach {
    if (name == "processDebugUnitTestJavaRes") dependsOn(extractPdfBoxUnitTestResources)
}



dependencies {
    // AndroidX & Lifecycle
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")

    // Jetpack Compose & Material 3
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Stable native Ink authoring; Compose authoring is not needed for this overlay.
    implementation("androidx.ink:ink-authoring:1.0.0")
    implementation("androidx.ink:ink-rendering:1.0.0")
    implementation("androidx.ink:ink-brush:1.0.0")
    implementation("androidx.ink:ink-strokes:1.0.0")

    // Navigation Compose
    implementation("androidx.navigation:navigation-compose:2.10.2")

    // Room Database
    val roomVersion = "2.8.4"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Image loading
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Coroutines & Datastore
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // Networking & OkHttp
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")

    // Google Play Services Auth (OAuth 2.0 / Google Sign-In)
    implementation("com.google.android.gms:play-services-auth:21.2.0")

    // Storage Access Framework DocumentFile
    implementation("androidx.documentfile:documentfile:1.0.1")

    // WorkManager for background periodic synchronization
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    // PDF editing and OCR
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0-beta1")
    // Bundled Latin model: reader and searchable-copy OCR work on first use without a download.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:translate:17.0.3")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")

    // Testing
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.ink:ink-geometry:1.0.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
}
