package rego4k.stdlib.tokens

import rego4k.builtins.*
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.stdlib.go.fastjson.FastJson
import rego4k.stdlib.go.fastjson.FastJson.get
import rego4k.stdlib.go.fastjson.FastJson.string
import rego4k.stdlib.keys.Jwk
import rego4k.stdlib.keys.Keys
import rego4k.types.FunctionType
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.values.Str
import rego4k.values.Value
import java.util.Base64
import rego4k.optins.Rego4kVolatile

/**
 * The builtins that sign a token: `io.jwt.encode_sign_raw` and `io.jwt.encode_sign`. [randomSignatures] tells if they
 * sign with the algorithms of [randomAlgorithms]. [builtin] makes a builtin of the kind that [randomSignatures] gives, with its description.
 *
 * `Builtins.Pure.stdlib(regex)` has these builtins without the random signatures, as pure builtins. This function is public,
 * because the module `rego4k-builtins-stdlib-impure` makes them with the random signatures, as impure builtins.
 */
fun <B : Builtin> jwtSigningBuiltins(randomSignatures: Boolean, builtin: (String, FunctionType, String, (List<Value>) -> Value) -> B): List<B> = listOf(
    builtin("io.jwt.encode_sign_raw", Type.function("headers" to ScalarType.STRING, "payload" to ScalarType.STRING, "key" to ScalarType.STRING, result = "output" to ScalarType.STRING), "Encodes and optionally signs a JSON Web Token.") { args ->
        // OPA examines the type of the key first, then the headers and the payload.
        val key = args.strValue(2)
        Str(encodeSign(args.strValue(0), args.strValue(1), key, randomSignatures))
    },
    // As in OPA, an operand of any type becomes JSON. Only the type checker wants objects.
    builtin("io.jwt.encode_sign", Type.function("headers" to Type.objectOf(ScalarType.STRING, Type.ANY), "payload" to Type.objectOf(ScalarType.STRING, Type.ANY), "key" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "output" to ScalarType.STRING), "Encodes and optionally signs a JSON Web Token. Inputs are taken as objects, not encoded strings (see `io.jwt.encode_sign_raw`).") { args ->
        Str(encodeSign(Str(JsonWriter.write(args[0]).toString()), Str(JsonWriter.write(args[1]).toString()), Str(JsonWriter.write(args[2]).toString()), randomSignatures))
    },
)

/** An error of jwx's `jwsbb.HeaderGetString`. */
private class HeaderError(message: String) : Exception(message)

/** jwx's `jwsbb.HeaderParse` and `HeaderGetString`: the string member [name] of a JWS header, as fastjson reads it. */
private fun headerString(headers: Str, name: String): String = try {
    FastJson.parse(headers.bytes()).get(name)?.string() ?: throw HeaderError("jwsbb: header \"$name\" not found")
} catch (e: FastJson.ParseError) {
    throw HeaderError(e.message ?: "cannot parse JSON")
}

/** The JWS algorithms whose signature uses a random value, so that two signatures of the same input differ. */
private val randomAlgorithms = setOf("PS256", "PS384", "PS512", "ES256", "ES384", "ES512")

/**
 * OPA's `commonBuiltinJWTEncodeSign`, with the checks in its order. If [randomSignatures] is false, an algorithm of
 * [randomAlgorithms] fails, because its signature is impure.
 */
@Rego4kVolatile fun encodeSign(headers: Str, payload: Str, jwk: Str, randomSignatures: Boolean): String {
    val keys = try { Jwk.parse(jwk) } catch (e: Keys.KeyError) { throw BuiltinException(e.message!!) }
    val key = keys.firstOrNull() ?: throw BuiltinException("no keys found in JWK set")
    val alg = try { headerString(headers, "alg") } catch (e: HeaderError) { throw BuiltinException("missing or invalid 'alg' header: ${e.message}") }
    if (!Keys.knownAlg(alg)) throw BuiltinException("unknown JWS algorithm: $alg")
    val typ = try { headerString(headers, "typ") } catch (e: HeaderError) { null }
    if ((typ == null || typ == "JWT") && !JsonReader.isValid(payload.value)) throw BuiltinException("type is JWT but payload is not JSON")
    val enc = Base64.getUrlEncoder().withoutPadding()
    val signingInput = enc.encodeToString(headers.bytes()) + "." + enc.encodeToString(payload.bytes())
    val sig = try {
        val signingKey = key.signingKey(alg)
        if (!randomSignatures && alg in randomAlgorithms) throw BuiltinException("JWS algorithm $alg signs with a random value: add Builtins.Impure.stdlib")
        Keys.sign(alg, signingKey, signingInput.toByteArray())
    } catch (e: Keys.KeyError) {
        throw BuiltinException(e.message!!)
    }
    return signingInput + "." + enc.encodeToString(sig)
}
