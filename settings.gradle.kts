pluginManagement { repositories { google(); gradlePluginPortal(); mavenCentral() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }

rootProject.name = "music-touch"
include("core", "synth", "simulator")

// The Android modules need the Android SDK (ANDROID_HOME, or sdk.dir in local.properties):
// without it, core and the simulator still build and test.
val localSdk = file("local.properties").takeIf { it.exists() }?.readLines()
    ?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter("=")
if (System.getenv("ANDROID_HOME") != null || localSdk != null) include("probe")
