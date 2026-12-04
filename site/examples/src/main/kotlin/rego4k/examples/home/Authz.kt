package rego4k.examples.home

import org.http4k.format.Moshi
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.compile
import rego4k.engines.standard
import rego4k.http4k.parseValue
import rego4k.re2.Re2Engine

/** The decision of the policy [source] for the JSON body of a request, [requestBody]. */
fun allowed(source: String, requestBody: String): Boolean {
    // example home-authz
    val policy = Rego.standard(Re2Engine).compile(RegoFileName("authz.rego") to RegoFile(source))

    val input = Moshi.parseValue(requestBody)                    // rego4k-http4k-json
    val allowed = policy.allowed("data.authz.allow", input)
    // example end
    return allowed
}
