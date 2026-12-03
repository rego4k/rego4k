package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.code
import kotlinx.html.div
import kotlinx.html.h3
import kotlinx.html.id
import kotlinx.html.p
import kotlinx.html.pre
import kotlinx.html.span
import org.http4k.core.HttpHandler
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import rego4k.debugger.colours.jsonSpans
import rego4k.debugger.components.spans
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.values.Obj
import rego4k.values.Str
import java.util.Base64

/**
 * The decision of a policy for an example input, from the decision server: the response of the Data API, and the
 * response of the signed decisions. The pages call the [server] in the same process, as a client calls it over HTTP.
 */
internal class Decisions(private val server: HttpHandler) {
    /** The calls of the decision of the [policy] with the [example] as the input. */
    fun of(policy: DemoPolicy, example: SourceFile): List<Call> {
        val body = """{"input": ${example.text}}"""
        return listOf(
            Call("result", "The decision", policy.dataPath, server(Request(POST, policy.dataPath).body(body))),
            Call("signed", "The signed decision", policy.signedPath, server(Request(POST, policy.signedPath).body(body))),
        )
    }

    /**
     * A call of the decision server: the [id] and the [title] of its part of the page, the [path] of the request, and
     * the [response].
     */
    class Call(val id: String, val title: String, val path: String, val response: Response) {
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
    }
}

/** The element `decision` with the [calls], or with no content if there are none. */
@OptIn(Rego4kVolatile::class)
internal fun FlowContent.decision(calls: List<Decisions.Call>) {
    div {
        id = "decision"
        for (call in calls) {
            h3 { +call.title }
            p {
                code { +"POST ${call.path}" }
                +" "
                span("status") { +call.response.status.toString() }
            }
            pre {
                id = call.id
                spans(jsonSpans(call.text))
            }
        }
    }
}
