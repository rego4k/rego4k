package rego4k.examples.junit

import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.engines.standard
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.testing.TestRunner
import rego4k.testing.files.PolicyFiles
import rego4k.testing.junit.RegoTests
import java.io.File
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource

/**
 * The Rego tests of the guide "Test your Rego with JUnit" (`site/content/pages/guides/junit.md`), as JUnit tests. A Rego
 * test that fails also fails the build of this module.
 */
class PolicyTests {
    // example junit-policies
    @TestFactory
    fun policies() = RegoTests.junit(Rego.standard(), File("src/main/kotlin/rego4k/examples/policies"))
    // example end

    // example junit-bundle
    @TestFactory
    fun bundle() = RegoTests.junit(TestRunner(Rego.standard(), traced = true), PolicyFiles.bundle(Path.of("src/main/kotlin/rego4k/examples/policies")))
    // example end

    // example junit-clock
    @TestFactory
    fun hours() = RegoTests.junit(
        Rego(Builtins.stdlib + Builtins.provided, clock = InstantSource.fixed(Instant.parse("2026-01-15T10:00:00Z"))),
        File("src/test/kotlin/rego4k/examples/junit/hours"),
    )
    // example end
}
