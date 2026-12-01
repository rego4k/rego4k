package rego4k.stdlib.http

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.encodings.*
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import rego4k.values.*
import rego4k.stdlib.go.GoTime

/** `http.send`, with `java.net.http`. It supports the common request options. It accepts the caching options but ignores them.
 * It is impure, because it uses the network. */
internal object Http {
    private val allowed = setOf(
        "method", "url", "body", "raw_body", "headers", "enable_redirect", "force_json_decode", "force_yaml_decode",
        "tls_use_system_certs", "tls_ca_cert", "tls_ca_cert_file", "tls_ca_cert_env_variable", "tls_client_cert",
        "tls_client_cert_file", "tls_client_cert_env_variable", "tls_client_key", "tls_client_key_file",
        "tls_client_key_env_variable", "tls_insecure_skip_verify", "tls_server_name", "timeout", "cache", "force_cache",
        "force_cache_duration_seconds", "raise_error", "caching_mode", "max_retry_attempts", "cache_ignored_headers",
    )

    /** OPA's `validateHTTPRequestOperand`: the request has only known keys, and it has the keys `method` and `url`. */
    fun validateRequestOperand(req: Obj) {
        val invalid = req.keys.filter { (it as? Str)?.value !in allowed }
        if (invalid.isNotEmpty()) throw OperandTypeException("operand 1 invalid request parameters(s): ${RegoText.format(SetV(invalid))}")
        val missing = listOf(Str("method"), Str("url")).filter { it !in req.keys }
        if (missing.isNotEmpty()) throw OperandTypeException("operand 1 missing required request parameters(s): ${RegoText.format(SetV(missing))}")
    }

    val impure = listOf(
        Builtin.Impure("http.send", Type.function("request" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "response" to Type.objectOf(Type.ANY, Type.ANY)), calls = setOf("yaml.unmarshal")) { args ->
            val req = args.obj(0)
            validateRequestOperand(req)
            val raiseError = (req["raise_error"] as? Bool)?.value ?: true
            try {
                val method = ((req["method"] as? Str)?.value ?: throw OperandTypeException("method must be a string")).uppercase()
                val url = (req["url"] as? Str)?.value ?: throw OperandTypeException("url must be a string")
                val body: String? = (req["raw_body"] as? Str)?.value ?: req["body"]?.let { JsonWriter.write(it).toString() }
                val timeout = (req["timeout"] as? Str)?.let { Duration.ofNanos(GoTime.parseDuration(it).toLong()) }
                    ?: (req["timeout"] as? Num)?.let { Duration.ofNanos(it.value.toLong()) } ?: Duration.ofSeconds(5)
                val client = HttpClient.newBuilder()
                    .followRedirects(if ((req["enable_redirect"] as? Bool)?.value == true) HttpClient.Redirect.NORMAL else HttpClient.Redirect.NEVER)
                    .connectTimeout(timeout).build()
                val rb = HttpRequest.newBuilder(URI(url)).timeout(timeout)
                    .method(method, if (body != null) HttpRequest.BodyPublishers.ofString(body) else HttpRequest.BodyPublishers.noBody())
                (req["headers"] as? Obj)?.entries?.forEach { (k, v) -> rb.header((k as Str).value, (v as? Str)?.value ?: v.toString()) }
                val resp = client.send(rb.build(), HttpResponse.BodyHandlers.ofString())
                val raw = resp.body()
                val ctype = resp.headers().firstValue("content-type").orElse("")
                val parsed: Value? = when {
                    ctype.contains("json") || (req["force_json_decode"] as? Bool)?.value == true -> try { JsonReader.parse(raw) } catch (e: Exception) { null }
                    // YAML needs the yaml.unmarshal builtin (rego4k-builtins-yaml). Without it, the body is not decoded.
                    (ctype.contains("yaml") || (req["force_yaml_decode"] as? Bool)?.value == true) && "yaml.unmarshal" in builtins ->
                        try { call("yaml.unmarshal", Str(raw)) } catch (e: BuiltinException) { null }
                    else -> null
                }
                Obj(listOf(
                    Str("status") to Str("${resp.statusCode()}"),
                    Str("status_code") to Num(resp.statusCode()),
                    Str("body") to (parsed ?: Null),
                    Str("raw_body") to Str(raw),
                    Str("headers") to Obj(resp.headers().map().map { (k, v) -> Str(k.lowercase()) to Arr(v.map { Str(it) }) }),
                ))
            } catch (e: BuiltinException) {
                throw e
            } catch (e: Exception) {
                if (raiseError) throw BuiltinException(e.message ?: e.javaClass.simpleName)
                Obj(listOf(Str("status_code") to Num(0), Str("error") to Obj.of("code" to Str("eval_http_send_network_error"), "message" to Str(e.message ?: e.javaClass.simpleName))))
            }
        },
    )
}
