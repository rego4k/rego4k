package rego4k.httpsend.exchanges

/**
 * An error in a field of the request object, for example `"method" must be a string`. The builtin gives it as a
 * [SendError.located], with the location of the call.
 */
internal class RequestError(override val message: String, val isTypeError: Boolean = false) : Exception(message)
