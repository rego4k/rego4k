package rego4k.httpsend.exchanges

import org.http4k.core.Response
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.BuiltinException
import rego4k.encodings.JsonReader
import rego4k.httpsend.go.GoMime
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The response object of `http.send` for [response], as OPA's `prepareASTResult` makes it:
 * - `status` is the code and the description, for example `"200 OK"`. `status_code` is the code.
 * - `raw_body` is the body. `body` is the decoded body, or null (see [decode]).
 * - `headers` has the names in lower case. The value of each name is the list of its values, in their order.
 */
@Rego4kVolatile fun BuiltinContext.responseObject(response: Response, forceJsonDecode: Boolean, forceYamlDecode: Boolean): Obj {
    val payload = response.body.payload.duplicate()
    val raw = Str(ByteArray(payload.remaining()).also { payload.get(it) })
    val headers = response.headers.groupBy({ (name, _) -> name.lowercase() }, { (_, value) -> Str(value ?: "") })
    return Obj.of(
        "status" to Str("${response.status.code} ${response.status.description}"),
        "status_code" to Num(response.status.code),
        "body" to decode(raw, response.header("Content-Type") ?: "", forceJsonDecode, forceYamlDecode),
        "raw_body" to raw,
        "headers" to Obj(headers.map { (name, values) -> Str(name) to Arr(values) }),
    )
}

/**
 * The body [raw] as a value, or null if the builtin does not decode it or cannot decode it:
 * - If `force_json_decode` is true, or the [contentType] is `application/json` or `application/` with a subtype that
 *   ends with `+json`, the builtin reads the first JSON value of the body.
 * - Else, if `force_yaml_decode` is true, or the [contentType] has `application/yaml` or `application/x-yaml` in it
 *   (with this case), the builtin reads the body with the `yaml.unmarshal` builtin. Without that builtin
 *   (`rego4k-builtins-yaml`), the body is null.
 */
private fun BuiltinContext.decode(raw: Str, contentType: String, forceJsonDecode: Boolean, forceYamlDecode: Boolean): Value = when {
    forceJsonDecode || isJsonContentType(contentType) -> try {
        JsonReader.parseFirst(raw)
    } catch (e: JsonReader.JsonError) {
        Null
    }
    (forceYamlDecode || "application/yaml" in contentType || "application/x-yaml" in contentType) && "yaml.unmarshal" in builtins -> try {
        call("yaml.unmarshal", raw) ?: Null
    } catch (e: BuiltinException) {
        Null
    }
    else -> Null
}

/**
 * OPA's `isJSONType`: true if the media type of the `Content-Type` value [contentType] is `application/json`, or
 * `application/` with a subtype that ends with `+json`. For example, `application/problem+json; charset=utf-8` is JSON.
 */
@Rego4kVolatile fun isJsonContentType(contentType: String): Boolean {
    val (type, subtype) = GoMime.mediaType(contentType)?.split('/')?.takeIf { it.size == 2 } ?: return false
    return type == "application" && (subtype == "json" || subtype.endsWith("+json"))
}
