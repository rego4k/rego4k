package rego4k.site.guides

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.provided.provided
import rego4k.site.Artifacts
import rego4k.stdlib.stdlib
import rego4k.testing.TestRunner
import rego4k.testing.files.PolicyFiles
import rego4k.testing.junit.RegoTests
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource

/**
 * The examples of the guide "Test your Rego with JUnit" (`pages/guides/junit.md`). The factories run the Rego tests of
 * the policies of the guides, so a Rego test that fails also fails this test.
 */
class JunitGuideTest {
    @Test
    fun `the build file names modules of the repository`() {
        val buildFile = $$"""
            // example junit-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-core")
                implementation("dev.rego4k:rego4k-builtins-stdlib-pure")
                testImplementation("dev.rego4k:rego4k-testing-junit")
                testImplementation("org.junit.jupiter:junit-jupiter")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    // example junit-policies
    @TestFactory
    fun policies() = RegoTests.junit(Rego(Builtins.stdlib), File("src/test/kotlin/rego4k/site/guides/policies"))
    // example end

    // example junit-bundle
    @TestFactory
    fun bundle() = RegoTests.junit(TestRunner(Rego(Builtins.stdlib), traced = true), PolicyFiles.bundle(Path.of("src/test/kotlin/rego4k/site/guides/policies")))
    // example end

    // example junit-clock
    @TestFactory
    fun hours() = RegoTests.junit(
        Rego(Builtins.stdlib + Builtins.provided, clock = InstantSource.fixed(Instant.parse("2026-01-15T10:00:00Z"))),
        File("src/test/kotlin/rego4k/site/guides/hours"),
    )
    // example end
}
