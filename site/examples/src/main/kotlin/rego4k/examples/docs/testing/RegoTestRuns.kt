package rego4k.examples.docs.testing

import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.compile
import rego4k.engines.standard
import rego4k.examples.policies
import rego4k.httpsend.httpSend
import rego4k.stdlib.stdlib
import rego4k.testing.Outcome
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import rego4k.testing.run
import rego4k.testing.files.PolicyFiles
import rego4k.testing.reports.PrettyReport
import rego4k.re2.Re2Engine

/** The results of the Rego tests of the policies of the guides, and the text of `opa test -v`. */
fun testResults(): Pair<List<TestResult>, String> {
    // example docs-testing-runner
    val runner = TestRunner(Rego.standard(Re2Engine))
    // as `opa test policies`
    val results = runner.run(PolicyFiles.read(policies))
    // the text of `opa test -v`
    val report = PrettyReport.text(results, verbose = true)
    val passed = results.all { it.outcome == Outcome.PASS }
    // example end
    check(passed) { report }
    return results to report
}

/** The manager of alice, from a policy that calls `http.send`, with a staff directory in memory. */
fun managerOfAlice(): Any? {
    // example docs-testing-http-send
    val staffDirectory = routes(
        "/staff/{id}" bind GET to {
            Response(OK)
                .header("Content-Type", "application/json")
                .body("""{"manager": "bob"}""")
        },
    )
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.httpSend(staffDirectory))
    val policy = rego.compile(
        RegoFileName("staff.rego") to RegoFile(
            "package staff\n\nmanager := http.send(" +
                "{\"method\": \"GET\", \"url\": \"https://directory/staff/alice\"}" +
                ").body.manager\n",
        ),
    )
    // "bob"
    val manager = policy.eval("data.staff.manager")?.toKotlin()
    // example end
    return manager
}
