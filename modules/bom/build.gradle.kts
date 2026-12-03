// The BOM names the version of each published module in `modules`. The build makes the list from the modules. Thus a
// new module in `modules` is in the BOM with no change to this file. A module with `published=false` in its
// `gradle.properties`, for example the demo of the server, is not in the BOM.

import org.gradle.api.publish.maven.tasks.GenerateMavenPom
import rego4k.gradle.publishing.BomModules

plugins {
    `java-platform`
    id("published")
}

val modulesDir = rootDir.resolve("modules")
val libraries = rootProject.subprojects.filter { it != project && it.projectDir.startsWith(modulesDir) && it.findProperty("published") != "false" }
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
