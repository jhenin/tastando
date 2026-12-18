plugins {
    kotlin("jvm")
    application
}

dependencies {
    implementation(project(":core"))
    implementation(project(":synth"))
    testImplementation(kotlin("test"))
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application { mainClass = "org.musictouch.simulator.MainKt" }

tasks.named<JavaExec>("run") { workingDir = rootProject.projectDir }

tasks.test {
    useJUnitPlatform()
    systemProperty("testScores", project(":core").file("src/test/scores").path)
    systemProperty("previews", layout.buildDirectory.dir("previews").get().asFile.path)
}
