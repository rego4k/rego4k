package rego4k.httpsend.exchanges

import rego4k.ast.sources.Location
import rego4k.builtins.BuiltinException
import rego4k.builtins.OperandTypeException
import rego4k.errors.RegoException
import rego4k.httpsend.go.GoStrconv
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * An error of `http.send`. OPA gives it in one of two forms:
 * - With `raise_error: false`, the call gives the [result] `{"status_code": 0, "error": {"code": code, "message": message}}`.
 * - Else, the call raises [raised]. In non-strict mode, the call is then undefined.
 *
 * The [code] is `eval_http_send_network_error` if the handler failed, and `eval_http_send_internal_error` for all other errors.
 *
 * The constructor is private, because the [code] must be one of these two codes. The functions of the companion make an
 * error.
 */
@Rego4kVolatile class SendError private constructor(
    val code: String,
    override val message: String,
    private val raisedMessage: String,
    private val isTypeError: Boolean,
) : Exception(message) {

    val result: Obj get() = Obj.of("status_code" to Num(0), "error" to Obj.of("code" to Str(code), "message" to Str(message)))

    val raised: BuiltinException get() = if (isTypeError) OperandTypeException(raisedMessage) else BuiltinException(raisedMessage)

    /** This error as a value, for the cache of the query. [of] gives the error again. */
    fun toValue(): Obj = Obj.of("code" to Str(code), "message" to Str(message), "raised" to Str(raisedMessage), "type_error" to Bool(isTypeError))

    companion object {
        private const val INTERNAL = "eval_http_send_internal_error"
        private const val NETWORK = "eval_http_send_network_error"

        /**
         * An error that OPA gives as an error of the builtin at [location]. Its message has the location and the code of
         * the evaluation error, for example `policy.rego:3: eval_builtin_error: http.send: "method" must be a string`.
         */
        fun located(location: Location?, error: RequestError): SendError {
            val code = if (error.isTypeError) RegoException.EVAL_TYPE else RegoException.BUILTIN
            val message = RegoException(code, "http.send: ${error.message}", location).fullMessage
            return SendError(INTERNAL, message, error.message, error.isTypeError)
        }

        /** An error that OPA gives with the plain [message], for example `invalid value 1.5 for field "max_retry_attempts"`. */
        fun plain(message: String) = SendError(INTERNAL, message, message, isTypeError = false)

        /**
         * The failure of the handler for the request with the method [op] (for example `Get`) to [url], as Go's `url.Error`
         * gives it: `Get "http://localhost/x": Connection Refused`. If the failure is a time-out, OPA raises the
         * message `Get http://localhost/x: request timed out`.
         */
        fun network(op: String, url: String, cause: String, isTimeout: Boolean = false): SendError {
            val message = "$op ${GoStrconv.quote(url)}: $cause"
            return SendError(NETWORK, message, if (isTimeout) "$op $url: request timed out" else message, isTypeError = false)
        }

        /** The error of [value], a value that [toValue] gave. */
        fun of(value: Obj) = SendError(
            (value["code"] as Str).value, (value["message"] as Str).value, (value["raised"] as Str).value, (value["type_error"] as Bool).value,
        )
    }
}
