package rego4k.bundles.signing.jwt

import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.Obj
import rego4k.values.Value
import java.util.Base64

/**
 * A JWS in compact form: `<header>.<payload>.<signature>`, each part in base64url with no padding.
 * As in Go's `base64.RawURLEncoding`, a part with padding (`=`) is an error.
 * The header is a JSON object. The payload is a JSON value, and its reader checks its type. The signature covers the text `<header>.<payload>`.
 * ```
 * eyJhbGciOiJSUzI1NiJ9.eyJmaWxlcyI6W119.c2lnbmF0dXJl
 * // header {"alg":"RS256"}, payload {"files":[]}
 * ```
 */
internal class Jws(val header: Obj, val payload: Value, val signingInput: ByteArray, val signature: ByteArray) {
    companion object {
        private val encoder = Base64.getUrlEncoder().withoutPadding()
        private val decoder = Base64.getUrlDecoder()

        fun parse(token: String): Jws {
            val parts = token.split('.')
            if (parts.size != 3) throw BundleException("failed to split compact JWT: expected 3 parts")
            val header = json(parts[0], "header") as? Obj ?: throw BundleException("the JWT header is not a JSON object")
            return Jws(header, json(parts[1], "payload"), "${parts[0]}.${parts[1]}".toByteArray(), base64(parts[2], "signature"))
        }

        /** The token for [header] and [payload]. [sign] gives the signature of the signing input. */
        fun encode(header: Obj, payload: Obj, sign: (ByteArray) -> ByteArray): String {
            val input = encoder.encodeToString(JsonWriter.write(header).toString().toByteArray()) + "." +
                encoder.encodeToString(JsonWriter.write(payload).toString().toByteArray())
            return input + "." + encoder.encodeToString(sign(input.toByteArray()))
        }

        private fun json(part: String, name: String): Value = try {
            JsonReader.parse(String(base64(part, name)))
        } catch (e: JsonReader.JsonError) {
            throw BundleException("the JWT $name is not valid JSON: ${e.message}", e)
        }

        private fun base64(part: String, name: String): ByteArray {
            val padding = part.indexOf('=')
            if (padding >= 0) throw BundleException("failed to base64 decode JWT $name: illegal base64 data at input byte $padding")
            return try {
                decoder.decode(part)
            } catch (e: IllegalArgumentException) {
                throw BundleException("failed to base64 decode JWT $name", e)
            }
        }
    }
}
