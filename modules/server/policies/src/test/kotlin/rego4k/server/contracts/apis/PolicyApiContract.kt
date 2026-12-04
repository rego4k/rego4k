package rego4k.server.contracts.apis

import org.http4k.core.Method.DELETE
import org.http4k.core.Method.GET
import org.http4k.core.Method.PUT
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import rego4k.server.TestServers
import rego4k.server.contracts.ContractCase.Companion.error
import rego4k.server.contracts.ContractCase.Companion.members
import rego4k.values.*

/**
 * OPA's contract for the Policy API, on the bundle of the tests. The bundle has the name `default`, so the ID of its
 * module is `default/authz/policy.rego`. OPA also gives `ast`, the JSON of the compiled module, which is not in the
 * contract: rego4k does not give it. A bundle owns all the paths, so OPA refuses each write.
 */
object PolicyApiContract {
    private const val ID = "default/authz/policy.rego"
    private val raw = Str(TestServers.bundle.resolve("authz/policy.rego").toFile().readText())

    /** Checks that the [module] has the ID and the source of the module of the bundle. */
    private fun module(module: Value?) {
        check((module as Obj)["id"] == Str(ID)) { "the module is $module" }
        check(module["raw"] == raw) { "the module is $module" }
    }

    val cases = listOf(
        members("the list of the modules", Request(GET, "/v1/policies"), OK) { body -> module((body["result"] as Arr).items.single()) },
        members("a module", Request(GET, "/v1/policies/$ID"), OK) { body -> module(body["result"]) },
        members("a module, with its ID in one segment", Request(GET, "/v1/policies/default%2Fauthz%2Fpolicy.rego"), OK) { body -> module(body["result"]) },
        error("a module that does not exist", Request(GET, "/v1/policies/nope"), NOT_FOUND, "resource_not_found", "storage_not_found_error: policy id \"nope\""),
        error("a new module", Request(PUT, "/v1/policies/x").body("package x"), BAD_REQUEST, "invalid_parameter", "all paths owned by bundle \"default\""),
        error("a change of a module", Request(PUT, "/v1/policies/$ID").body("package authz"), BAD_REQUEST, "invalid_parameter", "all paths owned by bundle \"default\""),
        error("a delete of a module", Request(DELETE, "/v1/policies/$ID"), BAD_REQUEST, "invalid_parameter", "all paths owned by bundle \"default\""),
        error("a delete of a module that does not exist", Request(DELETE, "/v1/policies/x"), NOT_FOUND, "resource_not_found", "storage_not_found_error: policy id \"x\""),
    )
}
