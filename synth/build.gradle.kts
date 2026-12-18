// The synthesiser: FluidSynth, through JNA. Shared by the simulator and, later, the Android app:
// no desktop or Android code here.
plugins { kotlin("jvm") }

dependencies {
    implementation(project(":core"))
    implementation("net.java.dev.jna:jna:5.19.1")
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    systemProperty("sounds", rootProject.file("sounds").path)
    systemProperty("samples", rootProject.file("samples").path)
}
