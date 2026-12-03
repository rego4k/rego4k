package rego4k.server.shaking

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.encodings.JsonReader
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/** The dry run of tree shaking as JSON, for the default bundle and for a named bundle. */
class DryRunApiTest {
    private val server = ShakingServers.server()

    private fun get(path: String) = server(Request(GET, path))

    private fun json(path: String): Obj = get(path).let { response ->
        assertEquals(OK, response.status, response.bodyString())
        JsonReader.parse(response.bodyString()) as Obj
    }

    private fun strings(value: Value?) = (value as Arr).map { (it as Str).value }

    @Test
    fun `the dry run has the counts, the removed files, the builtins and the lines of each file`() {
        val dryRun = json("/v1/shaking?entrypoint=authz/allow")
        assertEquals("default", (dryRun["bundle"] as Str).value)
        assertEquals(listOf("authz/allow"), strings(dryRun["entrypoints"]))
        assertEquals(
            JsonReader.parse("""{"keptLines": 11, "deletedLines": 10, "addedLines": 3, "keptFiles": 3, "removedFiles": 1}"""),
            dryRun["counts"],
        )
        assertEquals(listOf("lib/time.rego"), strings(dryRun["removedFiles"]))
        assertEquals(true, "internal.member_2" in strings(dryRun["builtins"]))
        val roles = (dryRun["files"] as Arr).map { it as Obj }.single { it["path"] == Str("lib/roles.rego") }
        assertEquals(
            JsonReader.parse("""{"change": "deleted", "text": "can_audit(user) if user in data.roles.auditors", "row": 7}"""),
            (roles["lines"] as Arr).last(),
        )
        assertEquals(Str("package lib.roles\n\n# Admins can do anything.\nis_admin(user) if user in data.roles.admins\n"), roles["shaken"])
        val time = (dryRun["files"] as Arr).map { it as Obj }.single { it["path"] == Str("lib/time.rego") }
        assertEquals(null, time["shaken"])
    }

    @Test
    fun `a named bundle, as in the example of the README, and two entrypoints`() {
        val billing = json("/bundles/billing/v1/shaking?entrypoint=billing/allow")
        assertEquals(listOf("billing/allow"), strings(billing["entrypoints"]))
        assertEquals(listOf("lt"), strings(billing["builtins"]))
        assertEquals(JsonReader.parse("""{"keptLines": 3, "deletedLines": 2, "addedLines": 0, "keptFiles": 1, "removedFiles": 0}"""), billing["counts"])
        val both = json("/v1/shaking?entrypoint=authz/allow&entrypoint=authz/deny")
        assertEquals(emptyList<String>(), strings(both["removedFiles"]))
    }

    @Test
    fun `an unknown bundle gives 404, and a request with no entrypoint or with an entrypoint with no rules gives 400`() {
        val unknown = get("/bundles/payroll/v1/shaking?entrypoint=a")
        assertEquals(NOT_FOUND, unknown.status)
        assertEquals("""{"code":"resource_not_found","message":"the server has no bundle payroll"}""", unknown.bodyString())
        assertEquals(BAD_REQUEST, get("/v1/shaking").status)
        assertEquals("invalid_parameter", (JsonReader.parse(get("/v1/shaking").bodyString()) as Obj)["code"].let { (it as Str).value })
        val nothing = get("/v1/shaking?entrypoint=authz/nothing")
        assertEquals(BAD_REQUEST, nothing.status)
        assertEquals(
            """{"code":"invalid_parameter","message":"the bundle has no rules and no data at the entrypoint authz/nothing"}""",
            nothing.bodyString(),
        )
    }
}
