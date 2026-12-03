// The Maven publication of a module in `packages`: `<group>:rego4k-<module>:<version>`, with the POM that Maven
// Central needs. `gradle.properties` holds the group, the version and the licence. "Publishing" in README.md tells how
// to publish. The `library` plugin applies this plugin to each module in `packages`, and the build file of `packages/bom` to the BOM.

import rego4k.gradle.publishing.readmeSummary

plugins {
    `maven-publish`
    signing
}

val publication = publishing.publications.register<MavenPublication>("maven") {
    artifactId = "rego4k-${project.name}"
    pom {
        name.set(artifactId)
        description.set(providers.fileContents(layout.projectDirectory.file("README.md")).asText.map(::readmeSummary))
        url.set("https://github.com/savagematt/rego4k")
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
            url.set("https://github.com/savagematt/rego4k")
            connection.set("scm:git:https://github.com/savagematt/rego4k.git")
            developerConnection.set("scm:git:ssh://git@github.com/savagematt/rego4k.git")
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

// The build signs the publications only if it has a key, for example from the environment variable
// `ORG_GRADLE_PROJECT_signingInMemoryKey` of a CI job. Without a key, a build needs no key.
val signingKey = providers.gradleProperty("signingInMemoryKey")
if (signingKey.isPresent) {
    signing {
        useInMemoryPgpKeys(signingKey.get(), providers.gradleProperty("signingInMemoryKeyPassword").orNull)
        sign(publishing.publications)
    }
}
