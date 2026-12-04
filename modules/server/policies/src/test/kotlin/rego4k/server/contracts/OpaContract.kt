package rego4k.server.contracts

import org.http4k.core.HttpHandler
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import rego4k.server.contracts.apis.CompileApiContract
import rego4k.server.contracts.apis.DataApiContract
import rego4k.server.contracts.apis.PolicyApiContract
import rego4k.server.contracts.apis.QueryApiContract

/**
 * The contract of OPA's REST API: the cases of each module, run against a [server] that hosts the bundle of the tests
 * as the default bundle. [Rego4kContractTest] runs them against rego4k in this process, and [OpaContractTest] against
 * `opa run --server` 1.23.0. Thus each case states a fact about OPA, and rego4k obeys it.
 */
abstract class OpaContract {
    /** The server under test. Each request of a case goes to it with a bearer token. */
    abstract val server: HttpHandler

    @TestFactory
    fun `the server obeys OPA's contract`(): List<DynamicTest> =
        (DataApiContract.cases + QueryApiContract.cases + CompileApiContract.cases + PolicyApiContract.cases).map { case ->
            DynamicTest.dynamicTest(case.name) { case.response(server(case.request.header("Authorization", "Bearer alice"))) }
        }
}
