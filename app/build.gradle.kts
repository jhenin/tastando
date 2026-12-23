// Music Touch for the BrailleSense 6. The logic is in core, the synthesiser in synth: here is only
// what touches the device.
plugins { id("com.android.application") }

// The only scores that go into the APK, which is published: samples/ may hold others, not ours to give.
val packedScores = setOf("berceaux.mxl", "Victoria.mxl")
val otherSamples = rootProject.file("samples").list().orEmpty().filter { it !in packedScores }

android {
    // The device's screen reader yields the Braille keys only to com.extra.han.* packages.
    namespace = "com.extra.han.musictouch"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.extra.han.musictouch"
        minSdk = 31 // Android 12, the BrailleSense 6
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
        // Where tools/publish-app.sh puts each version: version.properties and music-touch.apk.
        buildConfigField("String", "UPDATE_URL", "\"https://github.com/jhenin/music-touch/releases/latest/download/\"")
    }

    buildTypes {
        // For the emulator. Takes chords from adb (see MainActivity).
        debug {
            ndk { abiFilters += "x86_64" }
            // The PC, seen from the emulator: python3 -m http.server 8099
            buildConfigField("String", "UPDATE_URL", "\"http://10.0.2.2:8099/\"")
        }
        // For the device. Left unsigned: tools/build-device-apk.sh signs it.
        release {
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            isMinifyEnabled = false
        }
    }

    buildFeatures { aidl = true; buildConfig = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    sourceSets.getByName("main") {
        jniLibs.directories.add(file("native").path) // tools/fetch-fluidsynth-android.sh
        assets.directories.add(rootProject.file("samples").path)
        assets.directories.add(rootProject.file("sounds").path) // tools/fetch-soundfont.sh
    }
    androidResources {
        ignoreAssetsPattern = (listOf("!.*", "!*.part") + otherSamples.map { "!$it" }).joinToString(":")
        noCompress += "sf2"
    }
    packaging { jniLibs.useLegacyPackaging = true } // compressed in the APK
}

dependencies {
    implementation(project(":core"))
    implementation(project(":synth")) { exclude(group = "net.java.dev.jna") }
    implementation("net.java.dev.jna:jna:5.19.1@aar") // the same JNA, with its Android libraries
    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

// Nothing may be missing from what is handed over: an APK without sound would waste a session.
val checkFetched = tasks.register("checkFetched") {
    val needed = listOf(rootProject.file("sounds/GeneralUser-GS.sf2")) +
        listOf("arm64-v8a", "armeabi-v7a", "x86_64").flatMap { abi -> listOf("fluidsynth", "c++_shared").map { file("native/$abi/lib$it.so") } }
    doLast { needed.filterNot { it.exists() }.let { check(it.isEmpty()) { "Missing: $it. Run tools/fetch-soundfont.sh and tools/fetch-fluidsynth-android.sh" } } }
}
tasks.named("preBuild") { dependsOn(checkFetched) }
