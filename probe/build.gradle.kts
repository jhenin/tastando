// A probe for the BrailleSense 6: what its keys, media buttons, display and speech really send and
// accept, before the app is written. Logs everything to the screen, logcat and a file in Download.
plugins { id("com.android.application") }

// The APK's name, as the helper looks for it on the device.
base { archivesName = "music-touch-probe" }

android {
    // The device's screen reader yields the Braille keys only to com.extra.han.* packages.
    namespace = "com.extra.han.musictouch.probe"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.extra.han.musictouch.probe"
        minSdk = 31 // Android 12, the BrailleSense 6
        targetSdk = 37
        versionCode = 1
        versionName = "0.1"
    }

    buildFeatures { aidl = true }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    // The sample scores (freely distributable), to show a real line of the time map on the cells.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("samples"))
    androidResources { ignoreAssetsPattern = "!.*:!*.mscz" }
}

dependencies {
    implementation(project(":core"))
}

// The file handed to the helper, named exactly as the instructions say: build/helper/music-touch-probe.apk.
val helperApk by tasks.registering(Copy::class) {
    from(layout.buildDirectory.file("outputs/apk/debug/music-touch-probe-debug.apk"))
    into(layout.buildDirectory.dir("helper"))
    rename { "music-touch-probe.apk" }
}
tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy(helperApk) }
