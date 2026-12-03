// The BOM names the version of each published module in `modules`. The build makes the list from the modules. Thus a
// new module in `modules` is in the BOM with no change to this file.

import org.gradle.api.publish.maven.tasks.GenerateMavenPom
import nmcp.NmcpAggregationExtension
import rego4k.gradle.publishing.BomModules

plugins {
    `java-platform`
    id("published")
}

val modulesDir = rootDir.resolve("modules")
val libraries = rootProject.subprojects.filter { it != project && it.projectDir.startsWith(modulesDir) }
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

// The upload to the Central Portal: one deployment with the BOM and each module that it names. The Portal validates
// the deployment, but does not publish it (`USER_MANAGED`). The owner examines it in the Portal and publishes it.
// `nmcpZipAggregation` writes the deployment to `build/nmcp/zip/aggregation.zip` and does not upload it.
// `nmcpPublishAggregationToCentralPortal` uploads it with the user token in `MAVEN_CENTRAL_USERNAME` and
// `MAVEN_CENTRAL_PASSWORD`. Only the upload needs the token. The plugin `published` puts the plugin on the classpath, so
// this file applies it by its ID, without a version.
apply(plugin = "com.gradleup.nmcp.aggregation")
dependencies {
    "nmcpAggregation"(project(path))
    libraries.forEach { "nmcpAggregation"(project(it.path)) }
}
configure<NmcpAggregationExtension> {
    centralPortal {
        username.set(providers.environmentVariable("MAVEN_CENTRAL_USERNAME"))
        password.set(providers.environmentVariable("MAVEN_CENTRAL_PASSWORD"))
        publishingType.set("USER_MANAGED")
    }
}
