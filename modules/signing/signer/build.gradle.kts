// A signed decision names the version of rego4k that made it. Thus the build writes the version of the build into a
// Kotlin source file of this module.

import rego4k.gradle.signer.WriteVersion

plugins { id("library") }

val writeVersion = tasks.register<WriteVersion>("writeVersion") {
    description = "Writes the version of rego4k into a Kotlin source file"
    version.set(project.version.toString())
    directory.set(layout.buildDirectory.dir("generated/version"))
}

kotlin {
    sourceSets.named("main") { kotlin.srcDir(writeVersion.flatMap { it.directory }) }
}

dependencies {
    api(project(":signing-verifier"))
    api(project(":bundles-core"))

    testImplementation(project(":builtins-re2"))
    testImplementation(project(":builtins-stdlib-pure"))
    testImplementation(project(":builtins-stdlib-provided"))
    testImplementation(project(":builtins-stdlib-impure"))
    testImplementation(libs.archunit)
}
