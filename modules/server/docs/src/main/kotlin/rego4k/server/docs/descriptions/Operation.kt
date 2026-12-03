package rego4k.server.docs.descriptions

import rego4k.values.Obj
import rego4k.values.Value

/**
 * An operation of a description: the [method] (for example `POST`) on the [path], with its [parameters], the bodies of
 * its request ([requestBodies]) and its [responses].
 */
class Operation(
    val method: String,
    val path: String,
    val summary: String,
    val description: String,
    val parameters: List<Parameter>,
    val requestBodies: List<MediaType>,
    val responses: List<ApiResponse>,
) {
    companion object {
        /** The operation with the [method] on the [path] in the [json]. A reference names a schema of the [components]. */
        fun of(method: String, path: String, json: Value, components: Obj): Operation {
            val fields = json.fields()
            return Operation(
                method.uppercase(),
                path,
                fields["summary"].text(),
                fields["description"].text(),
                fields["parameters"].items().map { Parameter.of(it, components) },
                MediaType.all(fields["requestBody"].fields()["content"], components),
                fields["responses"].named().map { (status, response) -> ApiResponse.of(status, response, components) },
            )
        }
    }
}
