package rego4k.stdlib.http

import rego4k.builtins.OperandTypeException
import rego4k.values.Obj
import rego4k.values.RegoText
import rego4k.values.SetV
import rego4k.values.Str

/** The keys of the request object of `http.send` in OPA. */
private val allowed = setOf(
    "method", "url", "body", "raw_body", "headers", "enable_redirect", "force_json_decode", "force_yaml_decode",
    "tls_use_system_certs", "tls_ca_cert", "tls_ca_cert_file", "tls_ca_cert_env_variable", "tls_client_cert",
    "tls_client_cert_file", "tls_client_cert_env_variable", "tls_client_key", "tls_client_key_file",
    "tls_client_key_env_variable", "tls_insecure_skip_verify", "tls_server_name", "timeout", "cache", "force_cache",
    "force_cache_duration_seconds", "raise_error", "caching_mode", "max_retry_attempts", "cache_ignored_headers",
)

/**
 * OPA's `validateHTTPRequestOperand`: the [request] object has only the keys of `http.send`, and it has the keys
 * `method` and `url`. `providers.aws.sign_req` and `http.send` use it. It is public, because `http.send` is impure,
 * so it is in the module `rego4k-builtins-stdlib-impure`.
 */
fun validateHttpRequestOperand(request: Obj) {
    val invalid = request.keys.filter { (it as? Str)?.value !in allowed }
    if (invalid.isNotEmpty()) throw OperandTypeException("operand 1 invalid request parameters(s): ${RegoText.format(SetV(invalid))}")
    val missing = listOf(Str("method"), Str("url")).filter { it !in request.keys }
    if (missing.isNotEmpty()) throw OperandTypeException("operand 1 missing required request parameters(s): ${RegoText.format(SetV(missing))}")
}
