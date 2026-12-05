package rego4k.demo.pages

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
import rego4k.debugger.models.EditorText
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.server.signing.Inclusions
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import java.time.Duration
import java.util.Base64

/**
 * The decision of a policy for an input, from the decision server: the response of the Data API, and the response of
 * the signed decisions. The pages call the [server] in the same process, as a client calls it over HTTP.
 */
internal class Decisions(private val server: HttpHandler) {
    /**
     * The calls of the decision of the [policy] with the JSON text [input] as the input. An empty text is no input. The
     * call of the signed decision also sends the JSON text [signedInput] as `signedInput`, unless it is empty. It asks for
     * the values of the items in [include], for example `input,policy`, unless it is empty.
     */
    fun of(policy: DemoPolicy, input: String, signedInput: String, include: String): List<Call> {
        val members = listOfNotNull(input.takeIf { it.isNotBlank() }?.let { """"input": $it""" })
        val signedMembers = members + listOfNotNull(signedInput.takeIf { it.isNotBlank() }?.let { """"signedInput": $it""" })
        return listOf(
            call("result", "The decision", policy.dataPath, members.joinToString(", ", "{", "}")),
            call(SIGNED, "The signed decision", policy.signedPath + if (include.isEmpty()) "" else "?include=$include", signedMembers.joinToString(", ", "{", "}")),
        )
    }

    private fun call(id: String, title: String, path: String, body: String): Call {
        val start = System.nanoTime()
        val response = server(Request(POST, path).body(body))
        return Call(id, title, path, response, Duration.ofNanos(System.nanoTime() - start))
    }

    companion object {
        /** The id of the call of the signed decision. */
        const val SIGNED = "signed"
    }

    /**
     * A call of the decision server: the [id] and the [title] of its part of the page, the [path] of the request, the
     * [response], and the [time] that the server took to give it.
     */
    class Call(val id: String, val title: String, val path: String, val response: Response, val time: Duration) {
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
 * The values that a signed decision of the demo can include: the input and the policy source. The pages of the demo show
 * each policy to every visitor, so the demo turns on `dangerouslyAllowPolicyInAttestations`. The demo is public too, so it does
 * not turn on `dangerouslyAllowDataInAttestations`: a server with real data must not show it to each visitor.
 */
internal val DEMO_INCLUSIONS = Inclusions(allowInputInAttestations = true, dangerouslyAllowPolicyInAttestations = true)

/**
 * The element `decision`: the [calls] of the decision of the [input] for the [policy]. Below a signed decision, the
 * element `verification` verifies it (see [verification]). The [pure] decision, if there is one, comes last: the
 * decision of an engine with only the pure and the provided builtins. If the input is not JSON, the element shows its
 * errors, because the page does not call the server. If there are no calls, it tells how to ask for the decision.
 */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.decision(policy: DemoPolicy, input: EditorText, calls: List<Decisions.Call>, pure: PureDecision?) {
    section {
        id = "decision"
        when {
            input.errors.isNotEmpty() -> for (error in input.errors) p("text-error") { +error }
            calls.isEmpty() -> p("hint") {
                +"Click Decide"
                span("key-hint") { +" or press ${DECIDE_KEY.label}" }
                +" to ask the decision server."
            }
        }
        if (calls.isNotEmpty()) scrollPageIntoView()
        for (call in calls) {
            h2 { +call.title }
            // The signed decision links to the page of its format.
            if (call.id == "signed") p("docs") { docsLink(DocsLinks.SIGNED_DECISION) }
            p {
                code { +"POST ${call.path}" }
                +" "
                span("status") { +call.response.status.toString() }
                +" "
                span("time") { +"${call.time.toMillis()} ms" }
            }
            for (error in call.errors) p("text-error") { +error }
            pre {
                id = call.id
                spans(jsonSpans(call.text))
            }
            if (call.id == Decisions.SIGNED && call.response.status == OK) verification(Action(policy.verifyPath), null)
        }
        pure?.let { pureDecision(it) }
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
