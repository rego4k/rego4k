package rego4k.examples

import java.nio.file.Path

/**
 * The directory of the policies of the guides: `authz.rego` and its Rego tests. Gradle runs the programs and the tests
 * of this module in the directory of the module.
 */
val policies: Path = Path.of("src/main/kotlin/rego4k/examples/policies")
