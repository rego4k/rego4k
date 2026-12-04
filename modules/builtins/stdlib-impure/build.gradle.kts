plugins { id("library") }

dependencies {
    api(project(":builtins-stdlib-pure"))

    testImplementation(project(":builtins-stdlib"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-yaml"))
    testImplementation(project(":builtins-re2"))
    testImplementation(project(":bundles-core"))
    testImplementation(libs.snakeyaml.engine)
    testImplementation(libs.archunit)
    testImplementation(libs.jol.core)
}

tasks.test {
    // The host decides if `posixrules` is a link or a copy, and a copy has no zone name. This directory has the link that
    // the test "a zone file of the host that links to a zone" needs. `ZoneFiles` reads it before the directories of the host.
    environment("ZONEINFO", layout.projectDirectory.dir("src/test/kotlin/rego4k/zoneinfo").asFile.path)
}
