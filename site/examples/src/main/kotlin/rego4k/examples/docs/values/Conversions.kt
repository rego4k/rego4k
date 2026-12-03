package rego4k.examples.docs.values

import org.http4k.format.Jackson
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.http4k.fromValue
import rego4k.http4k.parseValue
import rego4k.values.Value

/** The input of a request as a value from Kotlin data, and the Kotlin data of the value. */
fun kotlinRoundTrip(): Pair<Value, Any?> {
    // example docs-values-kotlin
    val input = Value.of(
        mapOf(
            "method" to "GET",
            "user" to mapOf("name" to "alice", "roles" to setOf("viewer"), "age" to 42),
            "path" to listOf("reports", 7),
        ),
    )
    val kotlin = input.toKotlin()    // {method=GET, path=[reports, 7], user={age=42, name=alice, roles=[viewer]}}
    // example end
    return input to kotlin
}

/** The value of the JSON [requestBody], read with core and with Jackson, and the JSON text of a result. */
fun jsonValues(requestBody: String): List<Any> {
    // example docs-values-json
    val withCore = JsonReader.parse(requestBody)                 // rego4k-core
    val withJackson = Jackson.parseValue(requestBody)            // rego4k-http4k-json, with any http4k Json
    val node = Jackson.fromValue(withJackson)                    // a JsonNode of Jackson
    val text = JsonWriter.write(withCore).toString()             // the JSON text, as OPA writes it
    // example end
    return listOf(withCore, withJackson, node, text)
}
