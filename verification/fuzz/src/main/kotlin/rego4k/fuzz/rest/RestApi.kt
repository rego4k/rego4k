package rego4k.fuzz.rest

import org.http4k.core.Method
import org.http4k.core.Request
import rego4k.fuzz.comparison.Json
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.PropertyBreak
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import java.io.File
import kotlin.random.Random

/**
 * rego4k's REST API answers a random or broken request without a crash, and gives OPA's shape of an error. The target
 * sends the same request to rego4k (in this process) and to `opa run --server -b default`, both with the same bundle
 * (see [restBundle]). The property has two parts:
 * - rego4k must never give a server error (status 500 or more, or an exception from the handler) for a request that
 *   OPA answers with a status below 500. OPA rejects a broken request with a client error, so rego4k must too.
 * - If OPA rejects the request with status 400 and a JSON error body with a `code`, rego4k must also give a JSON error
 *   body with a `code`, because rego4k copies OPA's error body on the shared API.
 *
 * The target counts a request that OPA cannot answer, or that OPA answers with a server error, as not comparable: a
 * server error of OPA is a fault of OPA, not of rego4k.
 */
class RestApi(private val opa: File) : Target<RestCase> {
    override val name = "rest/opa"
    override val code = listOf("rego4k.server", "rego4k.server.opa", "rego4k.server.api", "rego4k.server.bundles")
    override val gateCount = 100

    override fun cases(seed: Long, index: Int) = listOf(restRequest("rest$seed-$index", Random(seed * 1_000_003 + index)))

    override fun examiner() = object : Examiner<RestCase> {
        private val bundle = restBundle()
        private val handler = rego4kRestHandler(bundle)
        private val opaServer = OpaRest(opa, bundle)

        override fun examine(case: RestCase): Verdict {
            val body = if (case.method in BODY_METHODS) case.body else null
            val opaResponse = opaServer.send(case.method, case.path, body) ?: return Verdict.Skipped("the OPA server could not answer")
            if (opaResponse.status >= 500) return Verdict.Skipped("the OPA server gave a server error")

            val rego = try {
                val request = Request(Method.valueOf(case.method), case.path).let { if (body != null) it.body(body) else it }
                handler(request).let { it.status.code to it.bodyString() }
            } catch (e: Throwable) {
                return break_("REST_CRASH", "REST_CRASH | ${e.javaClass.simpleName}", opaResponse.status, case, "the handler threw $e")
            }
            val (status, regoBody) = rego
            if (status >= 500) {
                return break_("REST_5XX", "REST_5XX", opaResponse.status, case, "rego4k gave status $status, but OPA gave ${opaResponse.status}")
            }
            if (opaResponse.status == 400 && status == 400 && hasCode(opaResponse.body) && !hasCode(regoBody)) {
                return break_("ERROR_SHAPE", "ERROR_SHAPE", opaResponse.status, case, "OPA gave an error body with a code, but rego4k did not: $regoBody")
            }
            return Verdict.Holds
        }

        override fun close() = opaServer.close()
    }

    /** The verdict for a request that breaks the property. [detail] says what is wrong, and goes into the reproduction. */
    private fun break_(kind: String, signature: String, opaStatus: Int, case: RestCase, detail: String) =
        PropertyBreak(kind, signature, "OPA status $opaStatus", "$detail\n\n${case.text}")

    private companion object {
        /** True if [body] is a JSON object with a `code`, as OPA's error body is. */
        fun hasCode(body: String): Boolean = try {
            (Json.parse(body) as? Json.Object)?.get("code") != null
        } catch (_: Exception) {
            false
        }
    }
}
