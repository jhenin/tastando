plugins {
    kotlin("jvm")
    application
}

dependencies {
    implementation(project(":core"))
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application { mainClass = "org.musictouch.simulator.MainKt" }

tasks.named<JavaExec>("run") { workingDir = rootProject.projectDir }

tasks.test {
    useJUnitPlatform()
    systemProperty("samples", rootProject.file("samples").path)
    systemProperty("previews", layout.buildDirectory.dir("previews").get().asFile.path)
}
