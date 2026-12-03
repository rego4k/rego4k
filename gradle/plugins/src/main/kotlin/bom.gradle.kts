// The BOM (`packages/bom`, `rego4k-bom`): a Maven BOM that names the version of each module in `packages`. The build
// makes the list from the modules. Thus a new module in `packages` is in the BOM with no change to this file.

import org.gradle.api.publish.maven.tasks.GenerateMavenPom
import rego4k.gradle.publishing.BomModules

plugins {
    `java-platform`
    id("published")
}

val packagesDir = rootDir.resolve("packages")
val libraries = rootProject.subprojects.filter { it != project && it.projectDir.startsWith(packagesDir) }
dependencies {
    constraints {
        libraries.forEach { api(it) }
    }
}

val bomModules = tasks.register<BomModules>("bomModules") {
    pom.fileProvider(tasks.named<GenerateMavenPom>("generatePomFileForMavenPublication").map { it.destination })
    published.set(provider {
        rootProject.subprojects.filter { it != project }.flatMap { p ->
            p.extensions.findByType<PublishingExtension>()?.publications?.withType<MavenPublication>().orEmpty()
                .map { "${it.groupId}:${it.artifactId}:${it.version}" }
        }
    })
}
tasks.named("check") { dependsOn(bomModules) }
