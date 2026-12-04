package rego4k.examples.why

import org.http4k.core.HttpHandler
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
import rego4k.httpsend.httpSend
import rego4k.stdlib.stdlib
import rego4k.values.Value
import rego4k.re2.Re2Engine

/** The manager of alice: a policy calls `http.send`, and a staff directory in memory gives the answer. */
fun managerOfAlice(): Value? {
    // example http-send-in-memory
    val staffDirectory: HttpHandler = routes(
        "/staff/{id}" bind GET to {
            Response(OK)
                .header("Content-Type", "application/json")
                .body("""{"manager": "bob"}""")
        },
    )
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.httpSend(staffDirectory))
    // example end
    val policy = rego.compile(
        RegoFileName("staff.rego") to RegoFile("package staff\n\nmanager := http.send({\"method\": \"GET\", \"url\": \"https://directory/staff/alice\"}).body.manager\n"),
    )
    return policy.eval("data.staff.manager")
}
