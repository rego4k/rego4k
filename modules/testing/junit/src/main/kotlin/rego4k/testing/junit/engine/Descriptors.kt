package rego4k.testing.junit.engine

import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestSource
import org.junit.platform.engine.UniqueId
import org.junit.platform.engine.support.descriptor.AbstractTestDescriptor
import org.junit.platform.engine.support.descriptor.ClassSource
import org.junit.platform.engine.support.descriptor.FilePosition
import org.junit.platform.engine.support.descriptor.FileSource
import rego4k.ast.sources.Location
import rego4k.testing.TestCase
import rego4k.testing.junit.RegoTestSuite
import rego4k.testing.rules.TestRule
import rego4k.testing.rules.TestRules
import java.io.File

/** The container of one [RegoTestSuite] class, with its parsed [rules] or the [error] of discovery. */
class SuiteDescriptor @JvmOverloads constructor(
    uniqueId: UniqueId,
    suiteClass: Class<out RegoTestSuite>,
    val suite: RegoTestSuite? = null,
    val rules: TestRules? = null,
    val error: Throwable? = null,
) : AbstractTestDescriptor(uniqueId, suiteClass.simpleName, ClassSource.from(suiteClass)) {
    override fun getType() = TestDescriptor.Type.CONTAINER
}

/** The container of all test rules in one Rego package, for example `data.authz_test`. */
class PackageDescriptor(uniqueId: UniqueId, pkg: String, location: Location?) :
    AbstractTestDescriptor(uniqueId, pkg, fileSource(location, withPosition = false)) {
    override fun getType() = TestDescriptor.Type.CONTAINER
}

/** One Rego test rule. A rule with dynamic test cases registers its [TestCaseDescriptor] children during execution. */
class RuleDescriptor(uniqueId: UniqueId, val test: TestRule) :
    AbstractTestDescriptor(uniqueId, test.name, fileSource(test.rule.location, withPosition = true)) {
    override fun getType() = if (test.hasTestCases) TestDescriptor.Type.CONTAINER_AND_TEST else TestDescriptor.Type.TEST
}

/** One dynamic test case of a rule with a var in its ref head, for example `test_sums[tc.note]`. */
class TestCaseDescriptor(uniqueId: UniqueId, case: TestCase, source: TestSource?) :
    AbstractTestDescriptor(uniqueId, case.name, source) {
    private val hasChildren = case.cases.isNotEmpty()
    override fun getType() = if (hasChildren) TestDescriptor.Type.CONTAINER else TestDescriptor.Type.TEST
}

private fun fileSource(location: Location?, withPosition: Boolean): FileSource? = location?.let {
    val file = File(it.file).absoluteFile
    if (withPosition) FileSource.from(file, FilePosition.from(it.row, it.col)) else FileSource.from(file)
}
