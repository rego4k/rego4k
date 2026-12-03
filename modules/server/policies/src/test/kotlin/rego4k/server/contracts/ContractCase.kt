package rego4k.server.contracts

import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import rego4k.encodings.JsonReader
import rego4k.values.*

/**
 * A case of OPA's contract: a [request], and the response that OPA 1.23.0 gives. The [response] fails with a message
 * if a response does not obey the contract. The contract states what OPA gives: the status, the body or the relevant
 * parts of the body, and for an error its code, its message and the codes of its errors of Rego.
 */
class ContractCase(val name: String, val request: Request, val response: (Response) -> Unit) {
    override fun toString() = name

    companion object {
        /** A case whose response has the [status] and the JSON [body], as a document: the order of keys and the white space do not matter. */
        fun json(name: String, request: Request, status: Status, body: String) = ContractCase(name, request) { response ->
            check(status, response)
            check(JsonReader.parse(body) == JsonReader.parse(response.bodyString())) { "the body is ${response.bodyString()}, not $body" }
        }

        /**
         * A case whose response is OPA's error with the [status], the [code], the [message], and the distinct codes of
         * its errors of Rego ([regoCodes]). The messages and the locations of the errors of Rego are not in the contract,
         * because they name the files of the server. The number of the errors is not in it either: for some parse
         * errors, OPA gives two errors where rego4k gives one.
         */
        fun error(name: String, request: Request, status: Status, code: String, message: String, regoCodes: Set<String> = emptySet()) =
            ContractCase(name, request) { response ->
                check(status, response)
                val body = JsonReader.parse(response.bodyString()) as Obj
                check(body["code"] == Str(code)) { "the code is ${body["code"]}, not $code" }
                check(body["message"] == Str(message)) { "the message is ${body["message"]}, not $message" }
                val codes = (body["errors"] as? Arr)?.items.orEmpty().map { ((it as Obj)["code"] as Str).value }.toSet()
                check(codes == regoCodes) { "the codes of the errors of Rego are $codes, not $regoCodes" }
            }

        /** A case whose response has the [status] and exactly the [body] text, for example the indented JSON of `pretty`. */
        fun text(name: String, request: Request, status: Status, body: String) = ContractCase(name, request) { response ->
            check(status, response)
            check(response.bodyString() == body) { "the body is ${response.bodyString()}, not $body" }
        }

        /** A case whose response has the [status], and a JSON object whose members obey [members]. */
        fun members(name: String, request: Request, status: Status, members: (Obj) -> Unit) = ContractCase(name, request) { response ->
            check(status, response)
            members(JsonReader.parse(response.bodyString()) as Obj)
        }

        private fun check(status: Status, response: Response) =
            check(response.status == status) { "the status is ${response.status}, not $status: ${response.bodyString()}" }
    }
}
