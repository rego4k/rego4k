package rego4k.server.shaking.api

import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.lens.Query
import rego4k.server.api.errors.ApiError
import rego4k.server.api.errors.ErrorBody
import rego4k.server.api.errors.errorBody
import rego4k.signing.verifier.bundles.BundleName

/** The entrypoints of the dry run, in the form of `opa build -e`, for example `authz/allow`. A request has one or more. */
val entrypoints = Query.multi.required("entrypoint", "An entrypoint, in the form of opa build -e, for example authz/allow. Give the parameter one time for each entrypoint")

/** The description of a route of the dry run in the OpenAPI description, with an example of each body. */
fun RouteMetaDsl.describeDryRun() {
    summary = "Show what tree shaking does to each file of the bundle, for the entrypoints, without a change to the bundle"
    description = "For each module and data file: the lines that the shaken bundle keeps, deletes and adds, and the shaken text. " +
        "A removed file has no shaken text. The response also has the builtins that the shaken bundle needs, and the numbers of lines and files."
    queries += entrypoints
    returning(OK, dryRunBody to EXAMPLE)
    returning(BAD_REQUEST, errorBody to ErrorBody(ApiError.INVALID_PARAMETER, "the bundle has no rules and no data at the entrypoint authz/nothing", null))
    returning(NOT_FOUND, errorBody to ErrorBody.of(ApiError.noBundle(BundleName("payroll"))))
}

/** A dry run of a module with a rule that the entrypoint does not reach, and of a module that it removes. */
private val EXAMPLE = DryRunBody(
    "default",
    listOf("authz/allow"),
    listOf("equal"),
    DryRunCounts(keptLines = 3, deletedLines = 4, addedLines = 0, keptFiles = 1, removedFiles = 1),
    listOf("lib/time.rego"),
    listOf(
        FileBody(
            "authz/policy.rego", false, 3, 2, 0,
            listOf(
                LineBody("kept", "package authz", 1, 1),
                LineBody("kept", "", 2, 2),
                LineBody("kept", "allow if input.user == \"admin\"", 3, 3),
                LineBody("deleted", "", 4, null),
                LineBody("deleted", "deny if input.blocked", 5, null),
            ),
            "package authz\n\nallow if input.user == \"admin\"\n",
        ),
        FileBody("lib/time.rego", true, 0, 2, 0, listOf(LineBody("deleted", "package lib.time", 1, null), LineBody("deleted", "weekend := false", 2, null)), null),
    ),
)
