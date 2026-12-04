// The Maven publication of a module in `modules`: `<group>:rego4k-<module>:<version>`, with the POM that Maven
// Central needs: the name, the description (the first sentence of the README of the module), the URL of the site,
// the licence, the developer and the SCM. `gradle.properties` holds the group, the version and the licence. "Publishing" in site/content/pages/project.md tells how
// to publish. The `library` plugin applies this plugin to each module in `modules`, and the build file of `modules/bom` to the BOM.

import rego4k.gradle.publishing.readmeSummary

// The plugin `com.gradleup.nmcp` publishes the publications of the module to a directory in `build/nmcp`. The BOM
// collects these directories into one deployment for the Central Portal (see `modules/bom/build.gradle.kts`).
plugins {
    `maven-publish`
    signing
    id("com.gradleup.nmcp")
}

val publication = publishing.publications.register<MavenPublication>("maven") {
    artifactId = "rego4k-${project.name}"
    pom {
        name.set(artifactId)
        description.set(providers.fileContents(layout.projectDirectory.file("README.md")).asText.map(::readmeSummary))
        url.set("https://rego4k.dev")
        licenses {
            license {
                name.set(providers.gradleProperty("licenceName"))
                url.set(providers.gradleProperty("licenceUrl"))
            }
        }
        developers {
            developer {
                id.set("savagematt")
                name.set("Matthew Savage")
                url.set("https://github.com/savagematt")
            }
        }
        scm {
            url.set("https://github.com/rego4k/rego4k")
            connection.set("scm:git:https://github.com/rego4k/rego4k.git")
            developerConnection.set("scm:git:ssh://git@github.com/rego4k/rego4k.git")
        }
    }
}

// Maven Central needs a sources jar and a Javadoc jar. The modules have no Java sources, so the Javadoc jar is empty.
// Maven Central accepts an empty Javadoc jar.
pluginManager.withPlugin("java-library") {
    extensions.configure<JavaPluginExtension> {
        withSourcesJar()
        withJavadocJar()
    }
    publication.configure { from(components["java"]) }
}
pluginManager.withPlugin("java-platform") {
    publication.configure { from(components["javaPlatform"]) }
}

// The archives are reproducible: two builds of the same commit write the same bytes, in any directory and on any
// machine. Thus anybody can build a release again and compare each jar with the jar on Maven Central (the workflow
// `reproduce`). An entry of an archive gets a fixed time and fixed permissions, and the entries have a fixed order.
// Gradle 9 does this by default. These lines make the requirement visible in the build.
tasks.withType<AbstractArchiveTask>().configureEach {
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}

// The build signs the publications only if it has a key, for example from the environment variable
// `ORG_GRADLE_PROJECT_signingInMemoryKey` of a CI job. Without a key, a build needs no key.
val signingKey = providers.gradleProperty("signingInMemoryKey")
if (signingKey.isPresent) {
    signing {
        useInMemoryPgpKeys(signingKey.get(), providers.gradleProperty("signingInMemoryKeyPassword").orNull)
        sign(publishing.publications)
    }
}
