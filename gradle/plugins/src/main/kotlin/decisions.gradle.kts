// The decision signing module (`packages/decisions/signing`). A signed decision names the version of rego4k that made it.
// Thus this plugin writes the version of the build into a Kotlin source file of the module.

import rego4k.gradle.decisions.WriteVersion

plugins {
    id("library")
}

val writeVersion = tasks.register<WriteVersion>("writeVersion") {
    description = "Writes the version of rego4k into a Kotlin source file"
    version.set(project.version.toString())
    directory.set(layout.buildDirectory.dir("generated/version"))
}

kotlin {
    sourceSets.named("main") { kotlin.srcDir(writeVersion.flatMap { it.directory }) }
}
