package rego4k.server.docs.descriptions

import rego4k.values.Value

/**
 * An OpenAPI 3 description, as the page shows it: the [title], the [version] and the [summary] of its `info`, and its
 * [operations]. The [path] is the path of the JSON on the server, for example `/openapi.json`.
 */
class Description(val path: String, val title: String, val version: String, val summary: String, val operations: List<Operation>) {
    companion object {
        /** The description in the [json], which the server serves at the [path]. */
        fun of(path: String, json: Value): Description {
            val fields = json.fields()
            val info = fields["info"].fields()
            val components = fields["components"].fields()["schemas"].fields()
            val operations = fields["paths"].named().flatMap { (operationPath, methods) ->
                methods.named().map { (method, operation) -> Operation.of(method, operationPath, operation, components) }
            }
            return Description(path, info["title"].text(), info["version"].text(), info["description"].text(), operations)
        }
    }
}
