package rego4k.server.signing

import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Body
import org.http4k.core.ContentType.Companion.APPLICATION_JSON
import org.http4k.core.Status.Companion.OK
import org.http4k.lens.string
import rego4k.server.api.describeErrors
import rego4k.server.api.receivingDataRequest
import rego4k.optins.Rego4kVolatile

/** The body of a signed decision: the JSON text of a DSSE envelope, as the signer wrote it. */
@Rego4kVolatile val envelope = Body.string(APPLICATION_JSON, "A DSSE envelope with an in-toto Statement v1 about the decision").toLens()

/** The description of a route of the signed decisions in the OpenAPI description, with an example of each body. */
@Rego4kVolatile fun RouteMetaDsl.describeSigned() {
    summary = "Evaluate the document at the path, with the input, and sign the decision"
    description = "The response is a DSSE envelope with an in-toto Statement v1 about the decision. It names the principal of " +
        "the caller. A signed decision needs an input. The server does not sign the decision of a query that called an impure builtin."
    receivingDataRequest()
    returning(OK, envelope to EXAMPLE_ENVELOPE)
    describeErrors()
}

/** A signed decision, shortened. */
private const val EXAMPLE_ENVELOPE = """{"payloadType":"application/vnd.in-toto+json","payload":"eyJfdHlwZSI6Imh0dHBzOi8vaW4tdG90by5pby9TdGF0ZW1lbnQvdjEi...",""" +
    """"signatures":[{"keyid":"decisions-2026","sig":"MEUCIQD...","x5c":["MIIBszCCAVmgAwIBAgI...","MIIBjDCCATKgAwIBAgI..."]}]}"""
