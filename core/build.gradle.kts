// The music logic. Pure Kotlin: nothing here may depend on the desktop or on Android.
plugins { kotlin("jvm") }

dependencies {
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("samples", rootProject.file("samples").path)
    systemProperty("testScores", file("src/test/scores").path)
}
