package rego4k.kinds

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.impure.stdlib
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.re2.Re2Engine

/**
 * The pure `io.jwt.encode_sign` and `io.jwt.encode_sign_raw` sign with `HS*`, `RS*` and `EdDSA`, because these
 * signatures are the same each time. The `ES*` and `PS*` signatures use a random value, so only the impure builtins
 * sign with them.
 */
class PureSignaturesTest {
    private val pure = Rego(Builtins.Pure.stdlib(Re2Engine), pure = true).compile(emptyMap())
    private val impure = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Impure.stdlib).compile(emptyMap())

    private val ecKey = """{"kty": "EC", "crv": "P-256", "x": "hQDG8gQsU1YvpTg0ZtiWlpWPG61wY9qkZ08o2Dz9Cqw", "y": "mU9R695S-7eejyqQOTweMXp2028be6CG4L0mxAu7_Y8", "d": "HmI6tnX68S96mPl4hYo2xpIhC45z-R1kL3DKtVdIyao"}"""
    private val ecPublicKey = """{"kty": "EC", "crv": "P-256", "x": "hQDG8gQsU1YvpTg0ZtiWlpWPG61wY9qkZ08o2Dz9Cqw", "y": "mU9R695S-7eejyqQOTweMXp2028be6CG4L0mxAu7_Y8"}"""

    /** The expected token comes from OPA 1.23.0. */
    @Test
    fun `a pure signature is the same each time`() {
        val call = """io.jwt.encode_sign({"alg": "HS256"}, {"sub": "alice"}, {"kty": "oct", "k": "c2VjcmV0"})"""
        assertEquals(pure.eval(call), pure.eval(call))
        assertEquals(Str("eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhbGljZSJ9.rSJzVkJH-KnHZ3uThGnEkzcC_XYwqhh3yjQhE5XM8Vc"), pure.eval(call))
    }

    @Test
    fun `the pure builtins do not sign with ES and PS`() {
        for ((name, call) in listOf(
            "io.jwt.encode_sign" to """io.jwt.encode_sign({"alg": "ES256"}, {}, $ecKey)""",
            "io.jwt.encode_sign_raw" to """io.jwt.encode_sign_raw(`{"alg": "ES256"}`, `{}`, `$ecKey`)""",
        )) {
            val e = assertThrows<RegoException> { pure.query("x := $call", strictBuiltinErrors = true) }
            assertEquals("$name: JWS algorithm ES256 signs with a random value: add Builtins.Impure.stdlib", e.message)
        }
    }

    @Test
    fun `the impure builtins sign with ES`() {
        val token = impure.eval("""io.jwt.encode_sign({"alg": "ES256"}, {"sub": "alice"}, $ecKey)""") as Str
        assertEquals(Bool.TRUE, impure.eval("io.jwt.verify_es256(\"${token.value}\", `$ecPublicKey`)"))
    }
}
