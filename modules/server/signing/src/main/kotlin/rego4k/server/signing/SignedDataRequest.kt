package rego4k.server.signing

import org.http4k.core.Body
import org.http4k.core.ContentType.Companion.APPLICATION_JSON
import org.http4k.lens.string
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.server.api.RequestBodies
import rego4k.values.*

/**
 * The body of a request for a signed decision: the body of the Data API, `{"input": ...}`, with the optional key
 * `signedInput`, the DSSE envelope of the input as an upstream signed it. A null [input] or [signedInput] is missing.
 */
class SignedDataRequest(val input: Value?, val signedInput: Value?) {
    fun json(): String =
        JsonWriter.write(Obj.of(*listOfNotNull(input?.let { "input" to it }, signedInput?.let { "signedInput" to it }).toTypedArray())).toString()

    companion object {
        /**
         * The request in [body]. The input is the input of `RequestBodies.data`, with its errors. The signed input is
         * the value of the key `signedInput`, or null. The signed decisions examine the signed input.
         */
        @Rego4kVolatile fun read(body: String): SignedDataRequest {
            val input = RequestBodies.data(body).input
            val json = if (body.isBlank()) null else JsonReader.parseFirst(body) as? Obj
            return SignedDataRequest(input, json?.get("signedInput")?.takeIf { it != Null })
        }
    }
}

/** The body of a request for a signed decision (see [SignedDataRequest.read]). */
@Rego4kVolatile val signedDataRequest = Body.string(APPLICATION_JSON, "The input document, and the input as an upstream signed it: {\"input\": ..., \"signedInput\": ...}")
    .map(SignedDataRequest::read, SignedDataRequest::json).toLens()
