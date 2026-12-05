package rego4k.signing.signer.records

import rego4k.signing.signer.Signing
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.TestKeys

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.builtins.calls.HiddenKeys
import rego4k.bundles.Bundle
import rego4k.errors.RegoException
import rego4k.provided.stdlib
import rego4k.re2.Re2Engine
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.verifier.Query
import rego4k.stdlib.stdlib
import rego4k.values.*

/** A signed decision holds only the keys of `opa.runtime` that the signer allows, because the runtime can hold secrets. */
class RuntimeDecisionTest {
    private val runtime = Value.of("version" to "1.0", "env" to Value.of("DB_PASSWORD" to "password-secret"))
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib, runtime = runtime)
    private val bundle = Bundle.of(listOf("p/p.rego" to "package p\n\nversion := opa.runtime().version\npassword := opa.runtime().env.DB_PASSWORD\n".toByteArray()))
    private val key = SigningKey("decisions", TestKeys.of(SignatureAlgorithm.ES256).signing, null)
    private val signing = Signing(rego, key)

    @Test
    fun `the query gets only the allowed keys of the runtime`() {
        val signer = signing.decision(bundle)
        val signed = signer.sign(Query.Entrypoint("p/version"), Obj.EMPTY, Obj.EMPTY, null)
        assertEquals(Str("1.0"), signed.decision.output)
        assertFalse(signed.envelope.contains("password-secret"))
        val error = assertThrows<RegoException> { signer.sign(Query.Entrypoint("p/password"), Obj.EMPTY, Obj.EMPTY, null) }
        assertEquals(HiddenKeys.UNRECORDED, error.code)
    }

    @Test
    fun `a signer can give the whole runtime, and each reader then sees it`() {
        val signed = signing.decision(bundle) { it.copy(dangerouslyRecordWholeRuntime = true) }.sign(Query.Entrypoint("p/password"), Obj.EMPTY, Obj.EMPTY, null)
        assertEquals(Str("password-secret"), signed.decision.output)
        val allowed = signing.decision(bundle) { it.copy(runtimeKeys = setOf("env")) }.sign(Query.Entrypoint("p/password"), Obj.EMPTY, Obj.EMPTY, null)
        assertTrue(allowed.envelope.isNotEmpty())
    }
}
