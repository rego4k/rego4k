plugins {
    kotlin("jvm") version "2.4.21"
    `java-library`
}

group = "rego4k"
version = "0.1.0-SNAPSHOT"

repositories { mavenCentral() }

kotlin { jvmToolchain(21) }

val http4kVersion = "6.61.0.0"

dependencies {
    api("org.http4k:http4k-format-core:$http4kVersion")
    implementation("dev.forkhandles:parser4k:3.2.1.2")
    implementation("org.snakeyaml:snakeyaml-engine:3.0.1")

    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("org.snakeyaml:snakeyaml-engine:3.0.1")
    testImplementation("org.http4k:http4k-format-jackson:$http4kVersion")
    testImplementation("org.http4k:http4k-format-gson:$http4kVersion")
    testImplementation("org.http4k:http4k-format-moshi:$http4kVersion")
}

// --- OPA conformance suite -------------------------------------------------
val opaVersion: String by project
val opaTestsDir = layout.buildDirectory.dir("opa-tests/$opaVersion")

val fetchOpaTests by tasks.registering {
    description = "Downloads the OPA YAML conformance test cases for $opaVersion"
    val out = opaTestsDir
    outputs.dir(out)
    doLast {
        val dir = out.get().asFile
        val tarball = File(temporaryDir, "opa.tar.gz")
        uri("https://codeload.github.com/open-policy-agent/opa/tar.gz/refs/tags/$opaVersion")
            .toURL().openStream().use { input -> tarball.outputStream().use { input.copyTo(it) } }
        dir.deleteRecursively(); dir.mkdirs()
        val proc = ProcessBuilder(
            "tar", "-xzf", tarball.absolutePath, "-C", dir.absolutePath,
            "--strip-components=6", "opa-${opaVersion.removePrefix("v")}/v1/test/cases/testdata/v1"
        ).inheritIO().start()
        check(proc.waitFor() == 0) { "failed to extract OPA test cases" }
    }
}

tasks.test {
    useJUnitPlatform()
    dependsOn(fetchOpaTests)
    systemProperty("opa.tests.dir", opaTestsDir.get().asFile.absolutePath)
    maxHeapSize = "2g"
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.SHORT }
}

// Debug helper: ./gradlew -q opaCase -Pnote='aggregates/count' prints compiled rules and the result of one case.
tasks.register<JavaExec>("opaCase") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("rego4k.OpaCaseKt")
    args(opaTestsDir.get().asFile.absolutePath, (project.findProperty("note") ?: "").toString())
}

// Debug helper: ./gradlew -q regoEval -Pq='1 + 1' evaluates a query and prints the bindings.
tasks.register<JavaExec>("regoEval") {
    dependsOn("testClasses")
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("rego4k.RegoEvalKt")
    args((project.findProperty("q") ?: "").toString())
}
