package rego4k.bundles.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.bundleOf
import rego4k.bundles.errors.BundleException
import rego4k.encodings.JsonReader
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

class RootsTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine))

    private fun bundle(vararg files: Pair<String, String>) = bundleOf(mapOf(".manifest" to """{"roots": ["authz", "lib/roles"]}""") + files)

    @Test
    fun `a package under a root is permitted`() {
        bundle("a.rego" to "package authz.rules\n", "b.rego" to "package lib.roles\n").compile(rego)
    }

    @Test
    fun `a package that is not under a root is an error`() {
        val e = assertThrows<BundleException> { bundle("a.rego" to "package lib.time\n").compile(rego) }
        assertEquals("manifest roots [authz lib/roles] do not permit 'package lib.time' in module 'a.rego'", e.message)
    }

    @Test
    fun `data under a root, and objects above a root, are permitted`() {
        bundle("data.json" to """{"authz": {"x": 1}, "lib": {"roles": {"admins": []}}}""").data(rego)
    }

    @Test
    fun `data that is not under a root is an error`() {
        val e = assertThrows<BundleException> { bundle("lib/data.json" to """{"time": 1}""").data(rego) }
        assertEquals("manifest roots [authz lib/roles] do not permit data at path '/lib/time'", e.message)
    }

    /** OPA accepted such data with lazy loading (#9684). */
    @Test
    fun `a scalar or an array above a root is an error`() {
        for (value in listOf("\"x\"", "[1]")) {
            val e = assertThrows<BundleException>(value) { bundle("lib/data.json" to value).data(rego) }
            assertEquals("manifest roots [authz lib/roles] do not permit data at path '/lib'", e.message)
        }
    }

    /** OPA found an overlap in roots that share only a prefix of their text (#1654, #4428). */
    @Test
    fun `roots that share only a prefix of their text do not overlap`() {
        Manifest("""{"roots": ["a", "apple", "authz/url", "authz/actions"]}""").roots
    }

    @Test
    fun `roots that overlap are an error`() {
        assertThrows<BundleException> { Manifest("""{"roots": ["authz", "authz/rules"]}""").roots }
    }

    @Test
    fun `a bundle with no roots permits all packages and data`() {
        bundleOf(mapOf("a.rego" to "package x\n", "data.json" to """{"y": 1}""")).run { compile(rego); data(rego) }
    }

    @Test
    fun `a manifest that is not valid JSON keeps the JSON error as the cause`() {
        val e = assertThrows<BundleException> { Manifest("{") }
        assertInstanceOf(JsonReader.JsonError::class.java, e.cause)
    }
}
