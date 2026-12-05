package rego4k.server.signing

import org.http4k.contract.RouteMetaDsl
import org.http4k.core.Body
import org.http4k.core.ContentType.Companion.APPLICATION_JSON
import org.http4k.core.Status.Companion.OK
import org.http4k.lens.string
import rego4k.encodings.JsonReader
import rego4k.server.api.describeErrors
import rego4k.optins.Rego4kVolatile
import rego4k.values.*

/** The body of a signed decision: the JSON text of a DSSE envelope, as the signer wrote it. */
@Rego4kVolatile val envelope = Body.string(APPLICATION_JSON, "A DSSE envelope with an in-toto Statement v1 about the decision").toLens()

/** The description of a route of the signed decisions in the OpenAPI description, with an example of each body. */
@Rego4kVolatile fun RouteMetaDsl.describeSigned() {
    summary = "Evaluate the document at the path, with the input, and sign the decision"
    description = "The response is a DSSE envelope with an in-toto Statement v1 about the decision. It names the principal of " +
        "the caller. A signed decision needs an input. The server does not sign the decision of a query that called an impure builtin. " +
        "The optional signedInput is a DSSE envelope with an in-toto Statement about the input, of the predicate type " +
        "https://rego4k.dev/input/v1. An upstream that the server trusts signs it. The decision then holds it. The server " +
        "refuses a signed input with a signature that does not verify, or for another input or path (400). It also refuses " +
        "a signed input outside the window of time, or with an id that it accepted before (400). The server can require a " +
        "signed input, or ignore it. The query parameter include asks for the values of the input, the data or the policy " +
        "source in the decision, next to their SHA-256. The server includes only the values that its configuration allows, " +
        "and refuses a request for another value (400)."
    queries += include
    receiving(signedDataRequest to EXAMPLE_REQUEST)
    returning(OK, envelope to EXAMPLE_ENVELOPE)
    describeErrors()
}

/** A request with a signed input, shortened. */
private val EXAMPLE_REQUEST = SignedDataRequest(
    Obj.of("user" to Str("alice")),
    JsonReader.parse(
        """{"payloadType":"application/vnd.in-toto+json","payload":"eyJfdHlwZSI6Imh0dHBzOi8vaW4tdG90by5pby9TdGF0ZW1lbnQvdjEi...",""" +
            """"signatures":[{"keyid":"billing-2026","sig":"MEUCIQC..."}]}""",
    ),
)

/** A signed decision, shortened. */
private const val EXAMPLE_ENVELOPE = """{"payloadType":"application/vnd.in-toto+json","payload":"eyJfdHlwZSI6Imh0dHBzOi8vaW4tdG90by5pby9TdGF0ZW1lbnQvdjEi...",""" +
    """"signatures":[{"keyid":"decisions-2026","sig":"MEUCIQD...","x5c":["MIIBszCCAVmgAwIBAgI...","MIIBjDCCATKgAwIBAgI..."]}]}"""
