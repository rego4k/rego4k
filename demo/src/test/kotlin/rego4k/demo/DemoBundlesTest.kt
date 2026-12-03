package rego4k.demo

import org.junit.jupiter.api.DynamicContainer.dynamicContainer
import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.demo.bundles.StaffDirectory
import rego4k.demo.files.DemoFiles
import rego4k.httpsend.httpSend
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.testing.TestRunner
import rego4k.testing.files.PolicyFiles
import rego4k.testing.junit.RegoTests
import rego4k.yaml.yaml

/**
 * The Rego tests of the demo bundles (`*_test.rego`), as JUnit tests: a container for each bundle, then a container for
 * each package and a test for each test rule. The builtins are the builtins of the demo. The tests of `expenses`
 * replace `http.send` with `with`, so they do not ask the [StaffDirectory].
 */
class DemoBundlesTest {
    private val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml + Builtins.httpSend(StaffDirectory))

    @TestFactory
    fun `the rego tests of the bundles`() = listOf("default", "expenses", "orders").map { name ->
        dynamicContainer(name, RegoTests.junit(TestRunner(rego, traced = true), PolicyFiles.bundle(DemoFiles.file("bundles/$name/rego").toPath())))
    }
}
