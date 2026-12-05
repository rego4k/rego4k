package rego4k.demo.pages.decisions

import kotlinx.html.FlowContent
import kotlinx.html.code
import kotlinx.html.h2
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.section
import kotlinx.html.span
import org.http4k.core.HttpHandler
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import rego4k.demo.verifications.verification
import rego4k.debugger.colours.jsonSpans
import rego4k.debugger.components.scrollPageIntoView
import rego4k.debugger.components.spans
import rego4k.debugger.models.Action
import rego4k.demo.bundles.PureDecision
import rego4k.demo.pages.DemoPolicy
import rego4k.debugger.models.EditorText
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import java.time.Duration
import java.util.Base64

/**
 * The decisions of the policies, from the decision server. The pages call the [server] in the same process, as a client
 * calls it over HTTP.
 */
internal class Decisions(private val server: HttpHandler) {
    /** The call for the decision of the [policy] with the JSON text [input] as the input. An empty text is no input. */
    fun unsigned(policy: DemoPolicy, input: String): Call =
        call(DecisionKind.UNSIGNED, policy.apiPath(DecisionKind.UNSIGNED), mapOf("input" to input))

    /**
     * The call for the signed decision of the [policy] with the JSON texts [input] and [signedInput]. An empty text is no
     * input. The signed decision includes the values of the items in [include], for example `input,policy`, unless it is
     * empty.
     */
    fun signed(policy: DemoPolicy, input: String, signedInput: String, include: String): Call {
        val query = if (include.isEmpty()) "" else "?include=$include"
        return call(DecisionKind.SIGNED, policy.apiPath(DecisionKind.SIGNED) + query, mapOf("input" to input, "signedInput" to signedInput))
    }

    /** Sends the JSON texts of the [members] that are not empty to the [path], as one JSON object. */
    private fun call(kind: DecisionKind, path: String, members: Map<String, String>): Call {
        val body = members.filterValues { it.isNotBlank() }.entries.joinToString(", ", "{", "}") { (name, json) -> """"$name": $json""" }
        val start = System.nanoTime()
        val response = server(Request(POST, path).body(body))
        return Call(kind, path, response, Duration.ofNanos(System.nanoTime() - start))
    }

    /**
     * A call of the decision server for a decision of the [kind]: the [path] of the request, the [response], and the
     * [time] that the server took to give it.
     */
    class Call(val kind: DecisionKind, val path: String, val response: Response, val time: Duration) {
        /**
         * The body of the response as indented JSON. The body of a signed decision is a DSSE envelope, and its payload
         * is in base64. The page shows the payload, the in-toto statement with the decision.
         */
        val text: String
            get() {
                val body = JsonReader.parse(response.bodyString())
                val payload = ((body as? Obj)?.get("payload") as? Str)?.value
                val shown = if (response.status == OK && payload != null) JsonReader.parse(String(Base64.getDecoder().decode(payload))) else body
                return JsonWriter.pretty(shown, "", "  ")
            }

        /**
         * The errors of Rego in an error response: the code and the message of each item of `errors`, for example
         * `eval_cancel_error: caller cancelled query execution: ...` if the evaluation used more than its budget.
         */
        val errors: List<String>
            get() {
                if (response.status == OK) return emptyList()
                val items = ((JsonReader.parse(response.bodyString()) as? Obj)?.get("errors") as? Arr)?.items.orEmpty()
                return items.mapNotNull { item -> (item as? Obj)?.let { "${(it["code"] as? Str)?.value}: ${(it["message"] as? Str)?.value}" } }
            }
    }
}

/**
 * The element `decision`: the [call] of the decision of the [input] for the [policy]. Below a signed decision, the
 * element `verification` verifies it (see [verification]). The [pure] decision, if there is one, comes last: the
 * decision of an engine with only the pure and the provided builtins. If the input is not JSON, the element shows its
 * errors, because the page does not call the server. If there is no call, it tells how to get the decision.
 */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.decision(policy: DemoPolicy, input: EditorText, call: Decisions.Call?, pure: PureDecision?) {
    section {
        id = "decision"
        when {
            input.errors.isNotEmpty() -> for (error in input.errors) p("text-error") { +error }
            call == null -> p("hint") {
                +"Click Decide"
                span("key-hint") { +" or press ${DECIDE_KEY.label}" }
                +" to ask the decision server."
            }
            else -> {
                scrollPageIntoView()
                response(call)
                if (call.kind == DecisionKind.SIGNED && call.response.status == OK) verification(Action(policy.verifyPath), null)
            }
        }
        pure?.let { pureDecision(it) }
    }
}

/** The request of the [call], the status and the time of its response, its errors, and its body in the element `result`. */
@OptIn(Rego4kVolatile::class)
private fun FlowContent.response(call: Decisions.Call) {
    h2 { +if (call.kind == DecisionKind.SIGNED) "The signed decision" else "The decision" }
    p {
        code { +"POST ${call.path}" }
        +" "
        span("status") { +call.response.status.toString() }
        +" "
        span("time") { +"${call.time.toMillis()} ms" }
    }
    for (error in call.errors) p("text-error") { +error }
    pre {
        id = "result"
        spans(jsonSpans(call.text))
    }
}

/**
 * The [decision] of an engine with only the pure and the provided builtins: its output, or the error of the engine. A
 * policy that calls an impure builtin, for example `http.send`, does not compile.
 */
@OptIn(Rego4kVolatile::class)
private fun FlowContent.pureDecision(decision: PureDecision) {
    h2 { +"With only pure builtins" }
    p { code { +"Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.yaml, pure = true)" } }
    when (decision) {
        is PureDecision.Output -> pre {
            id = "pure-result"
            spans(jsonSpans(JsonWriter.pretty(decision.value, "", "  ")))
        }
        is PureDecision.Refused -> {
            p("note") { +"The engine does not compile the policy. It has no impure builtin, for example http.send, so each call or replacement of one is an error:" }
            p("text-error") { id = "pure-error"; +decision.error }
        }
    }
}
