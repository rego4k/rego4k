package rego4k.testing.junit.engine

import org.junit.platform.engine.EngineDiscoveryRequest
import org.junit.platform.engine.ExecutionRequest
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestEngine
import org.junit.platform.engine.UniqueId

/**
 * The JUnit Platform [TestEngine] of rego4k (ID `rego4k`). JUnit discovers it through `ServiceLoader` when
 * `rego4k-testing-junit` is on the test classpath.
 *
 * [SuiteDiscovery] parses each `RegoTestSuite` into descriptors without evaluating tests, and [SuiteExecution]
 * compiles each suite once and runs the selected rules in parallel. If the classpath has no `RegoTestSuite`,
 * [discover] returns an empty engine descriptor.
 */
class RegoTestEngine : TestEngine {
    override fun getId(): String = ENGINE_ID

    override fun discover(discoveryRequest: EngineDiscoveryRequest, uniqueId: UniqueId): TestDescriptor =
        SuiteDiscovery.discover(discoveryRequest, uniqueId)

    override fun execute(request: ExecutionRequest) = SuiteExecution.execute(request)

    companion object {
        const val ENGINE_ID = "rego4k"
    }
}
