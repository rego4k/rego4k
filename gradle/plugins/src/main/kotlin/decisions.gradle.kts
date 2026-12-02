// The decision signing module (`packages/decisions/signing`). A signed decision names the version of rego4k that made it.
// Thus this plugin writes the version of the build into a Kotlin source file of the module.

plugins {
    id("library")
}

val rego4kVersion = version.toString()
val writeVersion = tasks.register("writeVersion") {
    description = "Writes the version of rego4k into a Kotlin source file"
    val dir = layout.buildDirectory.dir("generated/version")
    inputs.property("version", rego4kVersion)
    outputs.dir(dir)
    doLast {
        val file = dir.get().file("rego4k/decisions/signing/Rego4kVersion.kt").asFile
        file.parentFile.mkdirs()
        file.writeText("package rego4k.decisions.signing\n\n/** The version of rego4k. The build writes it. */\ninternal val REGO4K_VERSION = \"$rego4kVersion\"\n")
    }
}

kotlin {
    sourceSets.named("main") { kotlin.srcDir(writeVersion) }
}
