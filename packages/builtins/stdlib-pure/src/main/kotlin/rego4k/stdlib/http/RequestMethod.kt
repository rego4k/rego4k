package rego4k.stdlib.http

import rego4k.stdlib.go.GoStrconv

/** The characters that are not in a token of HTTP, other than the control characters and the space. */
private const val SEPARATORS = "()<>@,;:\\\"/[]?={}"

/**
 * The method of a request of `http.send`. OPA changes [method] to upper case, and Go's `http.NewRequest` changes an empty
 * method to `GET`. It is public, because the `http.send` builtins of `rego4k-builtins-stdlib-impure` and `rego4k-builtins-http4k-http-send` use it.
 *
 * Go accepts each method that is a token of HTTP, for example `PROPFIND`. For another method, the function throws an
 * [InvalidRequestException] with Go's message, for example `net/http: invalid method "A B"`.
 */
fun requestMethod(method: String): String {
    // Go's `strings.ToUpper` maps each code point to one code point. Kotlin's `uppercase` changes "ß" to "SS".
    val upper = buildString { method.codePoints().forEach { appendCodePoint(Character.toUpperCase(it)) } }.ifEmpty { "GET" }
    if (upper.any { it <= ' ' || it >= '\u007F' || it in SEPARATORS }) {
        throw InvalidRequestException("net/http: invalid method ${GoStrconv.quote(upper)}")
    }
    return upper
}
