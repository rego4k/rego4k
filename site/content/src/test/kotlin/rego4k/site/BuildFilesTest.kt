package rego4k.site

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The build files of the home page and of the guides. The programs of the pages are in `site/examples`, and its build
 * file names the projects of the repository. A user names the artifacts, so each build file of a page must name modules
 * that exist.
 */
class BuildFilesTest {
    @Test
    fun `the build file of the home page names modules of the repository`() {
        val buildFile = $$"""
            // example home-build-file
            dependencies {
                implementation(
                    platform("dev.rego4k:rego4k-bom:$rego4kVersion")
                )
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                // the regex engine of OPA
                implementation("dev.rego4k:rego4k-builtins-re2")
                testImplementation("dev.rego4k:rego4k-testing-junit")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `the build file of the library guide names modules of the repository`() {
        val buildFile = $$"""
            // example library-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                // the regex engine of OPA
                implementation("dev.rego4k:rego4k-builtins-re2")
                // only to convert the JSON of http4k
                implementation("dev.rego4k:rego4k-http4k-json")
                // your JSON library, for example Moshi or Kondor
                implementation("org.http4k:http4k-format-moshi")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `the build file of the server guide names modules of the repository`() {
        val buildFile = $$"""
            // example server-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                // OPA's REST API
                implementation("dev.rego4k:rego4k-server-policies")
                // signed decisions, if you need them
                implementation("dev.rego4k:rego4k-server-signing")
                // the debugger, if you need it
                implementation("dev.rego4k:rego4k-server-debugger")
                // the page of the OpenAPI descriptions
                implementation("dev.rego4k:rego4k-server-docs")
                implementation("dev.rego4k:rego4k-builtins-stdlib-provided")
                // the regex engine of OPA
                implementation("dev.rego4k:rego4k-builtins-re2")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `the build file of the JUnit guide names modules of the repository`() {
        val buildFile = $$"""
            // example junit-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                // the regex engine of OPA
                implementation("dev.rego4k:rego4k-builtins-re2")
                testImplementation("dev.rego4k:rego4k-testing-junit")
                testImplementation("org.junit.jupiter:junit-jupiter")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `the build file of the Java guide names modules of the repository`() {
        val buildFile = $$"""
            // example java-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                // the regex engine of OPA
                implementation("dev.rego4k:rego4k-builtins-re2")
                // optional: run Rego tests under JUnit 5
                testImplementation("dev.rego4k:rego4k-testing-junit")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `the Spring Boot build file of the Java guide names modules of the repository`() {
        val buildFile = $$"""
            // example java-spring-boot-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-server-policies")
                implementation("dev.rego4k:rego4k-server-debugger")
                implementation("dev.rego4k:rego4k-server-shaking")
                implementation("dev.rego4k:rego4k-server-docs")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                implementation("dev.rego4k:rego4k-builtins-re2")
                // bridges any http4k HttpHandler to a Jakarta Servlet
                implementation("org.http4k:http4k-bridge-servlet")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }
}
