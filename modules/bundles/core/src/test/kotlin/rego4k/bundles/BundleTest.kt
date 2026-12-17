package rego4k.bundles

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.inputStream
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.errors.RegoException
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFileName
import rego4k.bundles.files.WasmModule
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import rego4k.re2.Re2Engine

class BundleTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)

    /** PIT gives the path because it runs the tests from another module. */
    private val examples = Path.of(System.getProperty("bundle.test.examples", "src/test/kotlin/rego4k/bundles/examples"))
    private fun bytes(bundle: Bundle) = ByteArrayOutputStream().also { bundle.write(it) }.toByteArray()
    private fun allowed(bundle: Bundle, user: String) =
        rego.compile(bundle.modules).eval("data.authz.allow", Obj.of("user" to Str(user)), bundle.data(rego))

    @Test
    fun `a bundle with the modules of a cached policy gets it, and its roots are checked`() {
        val cache = RegoCache()
        val cached = Rego(Builtins.Pure.stdlib(Re2Engine), cache = cache)
        val module = "p.rego" to "package p\n\nx := 1\n"
        val first = bundleOf(mapOf(module, ".manifest" to """{"roots": ["p"]}""")).compile(cached)
        val second = bundleOf(mapOf(module, "data.json" to "{}")).compile(cached)
        assertSame(first.compiled, second.compiled)
        assertEquals(1L, cache.statistics.hits)
        assertThrows<BundleException> { bundleOf(mapOf(module, ".manifest" to """{"roots": ["q"]}""")).compile(cached) }
    }

    @Test
    fun `a bundle with the modules of a cached policy does not parse them`() {
        var parses = 0
        val countingYaml = Builtin.Pure("yaml.unmarshal", 1) { args -> parses++; Obj.of("title" to args[0]) }
        val cached = Rego(Builtins.Pure.stdlib(Re2Engine) + countingYaml, cache = RegoCache())
        val bundle = bundleOf(mapOf("p.rego" to "# METADATA\n# title: x\npackage p\n", ".manifest" to """{"roots": ["p"]}"""))
        bundle.compile(cached)
        assertEquals(1, parses)
        bundle.compile(cached)
        assertEquals(1, parses)
    }

    @Test
    fun `the errors of a bundle are in the order of its modules, with and without a cache`() {
        val manifest = ".manifest" to """{"roots": ["p"]}"""
        val notUnderRoot = "a.rego" to "package q\n"
        val parseError = "b.rego" to "package p\n\nx := \n"
        val compileError = "b.rego" to "package p\n\nx := y\n"
        for (rego in listOf(rego, Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache()))) {
            repeat(2) {
                assertThrows<BundleException> { bundleOf(mapOf(manifest, notUnderRoot, parseError)).compile(rego) }
                assertThrows<BundleException> { bundleOf(mapOf(manifest, notUnderRoot, compileError)).compile(rego) }
                assertThrows<BundleException> { bundleOf(mapOf(manifest, notUnderRoot, "b.rego" to "package p\n")).compile(rego) }
                assertEquals(RegoException.PARSE, assertThrows<RegoException> { bundleOf(mapOf(manifest, parseError, notUnderRoot)).compile(rego) }.code)
                assertEquals(RegoException.UNSAFE_VAR, assertThrows<RegoException> { bundleOf(mapOf(manifest, compileError)).compile(rego) }.code)
            }
        }
    }

    @Test
    fun `reads a bundle that opa build wrote`() {
        val bundle = examples.resolve("opa-build.tar.gz").inputStream().use { Bundle.read(it) }
        assertEquals(bundle, Bundle.read(examples.resolve("opa-build.tar.gz")))
        assertEquals(setOf(RegoFileName("authz/policy.rego")), bundle.modules.keys)
        assertEquals(setOf(DataFileName("data.json")), bundle.dataFiles.keys)
        assertEquals(Str("r1"), bundle.manifest!!.value["revision"])
        assertEquals(Bool.TRUE, allowed(bundle, "alice"))
        assertEquals(Bool.FALSE, allowed(bundle, "bob"))
    }

    @Test
    fun `reads a bundle directory, with each data file at the path of its directory`() {
        val bundle = Bundle.read(examples.resolve("bundle-dir"))
        assertEquals(setOf(DataFileName("data.yaml"), DataFileName("roles/admin/data.json")), bundle.dataFiles.keys)
        assertEquals(Obj.of("limits" to Obj.of("max" to Num(3)), "roles" to Obj.of("admin" to Obj.of("users" to Arr(Str("alice"))))), bundle.data(rego))
        assertEquals(Bool.TRUE, allowed(bundle, "alice"))
    }

    /** As `opa build -b` does, the reader ignores a symbolic link to a file and to a directory. */
    @Test
    fun `reads no symbolic link in a bundle directory`(@TempDir tmp: Path) {
        val outside = tmp.resolve("outside").createDirectories()
        outside.resolve("q.rego").writeText("package q\n")
        outside.resolve("sub").createDirectories().resolve("data.json").writeText("{}")
        val dir = tmp.resolve("bundle").createDirectories()
        dir.resolve("p.rego").writeText("package p\n")
        dir.resolve("q.rego").createSymbolicLinkPointingTo(outside.resolve("q.rego"))
        dir.resolve("sub").createSymbolicLinkPointingTo(outside.resolve("sub"))
        assertEquals(bundleOf(mapOf("p.rego" to "package p\n")), Bundle.read(dir))
    }

    @Test
    fun `a bundle that it writes and reads again is the same bundle`() {
        val bundle = bundleOf(mapOf("a.rego" to "package a\n", "x/data.json" to "{}", "${"d/".repeat(60)}b.rego" to "package b\n"))
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `a bundle keeps its example inputs, and writes them again`() {
        val bundle = bundleOf(mapOf("a.rego" to "package a\n", "examples/admin.input.json" to "{}", "b/examples/x.input.json" to "[]", "examples/x.json" to "1"))
        assertEquals(mapOf("examples/admin.input.json" to "{}", "b/examples/x.input.json" to "[]"), bundle.exampleInputs)
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `a bundle keeps the Markdown descriptions of its example inputs, and writes them again`() {
        val bundle = bundleOf(mapOf("a.rego" to "package a\n", "examples/admin.input.json" to "{}", "examples/admin.md" to "An *admin*.", "notes.md" to "x"))
        assertEquals(mapOf("examples/admin.md" to "An *admin*."), bundle.exampleDescriptions)
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `the same bundle always gives the same bytes`() {
        val one = bundleOf(mapOf("a.rego" to "package a\n", "b.rego" to "package b\n"))
        val two = bundleOf(mapOf("b.rego" to "package b\n", "a.rego" to "package a\n"))
        assertArrayEquals(bytes(one), bytes(two))
    }

    @Test
    fun `data files that give different values at the same path are a conflict`() {
        val bundle = bundleOf(mapOf("data.json" to """{"a": {"b": 1}}""", "a/data.json" to """{"b": 2}"""))
        assertEquals("data.json conflicts with other data at data.a.b", assertThrows<BundleException> { bundle.data(rego) }.message)
    }

    /** OPA gave only `bad document type` (#6803). */
    @Test
    fun `a data file at the root with a value that is not an object is an error`() {
        for (value in listOf("[1, 2, 3]", "null")) {
            assertEquals("data.json must hold a JSON object", assertThrows<BundleException> { bundleOf(mapOf("data.json" to value)).data(rego) }.message)
        }
    }

    @Test
    fun `data files that give objects at the same path merge`() {
        val bundle = bundleOf(mapOf("data.json" to """{"a": {"b": 1}}""", "a/data.json" to """{"c": 2}"""))
        assertEquals(Obj.of("a" to Obj.of("b" to Num(1), "c" to Num(2))), bundle.data(rego))
    }

    @Test
    fun `bundles that rego4k does not support cause an error`() {
        assertThrows<BundleException> { bundleOf(mapOf(".signatures.json" to "{}")) }
        assertThrows<BundleException> { bundleOf(mapOf("patch.json" to "{}")) }
        assertThrows<BundleException> { bundleOf(mapOf(".manifest" to """{"rego_version": 0}""", "a.rego" to "package a\n")) }
        assertThrows<BundleException> { bundleOf(mapOf(".manifest" to """{"file_rego_versions": {"/a.rego": 0}}""", "a.rego" to "package a\n")) }
    }

    /** `opa build -b` gives these messages. `opa eval -b` ignores `x/.signatures.json`: see [Bundle] for the reason that rego4k does not. */
    @Test
    fun `a manifest, a signature file and a patch file must be at the root, as in OPA`() {
        for (path in listOf("x/.manifest", "x/.signatures.json", "x/patch.json")) {
            assertEquals("bundle file \"$path\" must be at the bundle root", assertThrows<BundleException> { bundleOf(mapOf(path to "{}")) }.message)
        }
        assertEquals(listOf(listOf("q")), bundleOf(mapOf("a/../.manifest" to """{"roots": ["q"]}""")).roots.paths)
        val e = assertThrows<BundleException> { bundleOf(mapOf(".manifest" to "{}", "a/../.manifest" to "{}")) }
        assertEquals("bundle contains multiple manifest files: \".manifest\" and \"a/../.manifest\"", e.message)
    }

    /** A `.tar.gz` file with an entry for each of [files]. A path can occur more than one time. */
    private fun archive(vararg files: Pair<String, String>) =
        ByteArrayOutputStream().also { out -> BundleArchive.write(files.map { (path, text) -> path to text.toByteArray() }, out) }.toByteArray()

    /** The results come from OPA 1.23.0: `opa eval -b` and `opa build -b` give the same data. */
    @Test
    fun `data files at the same path merge, as in OPA`() {
        val bundle = Bundle.read(ByteArrayInputStream(archive("data.json" to """{"a": 1}""", "data.json" to """{"b": {"c": 2}}""", "./data.json" to """{"b": {"d": 3}}""")))
        assertEquals(Obj.of("a" to Num(1), "b" to Obj.of("c" to Num(2), "d" to Num(3))), bundle.data(rego))
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `data files at the same path that set the same key are a conflict, as in OPA`() {
        val bundle = Bundle.read(ByteArrayInputStream(archive("data.json" to """{"a": 1}""", "data.json" to """{"a": 1}""")))
        assertEquals("data.json conflicts with other data at data.a", assertThrows<BundleException> { bundle.data(rego) }.message)
    }

    /** `opa build -b` gives this error. `opa eval -b` keeps the last module. [Bundle.of] tells why rego4k copies `opa build`. */
    @Test
    fun `two modules at the same path are an error, as in opa build`() {
        val e = assertThrows<BundleException> { Bundle.read(ByteArrayInputStream(archive("p.rego" to "package p\n", "/p.rego" to "package p\n"))) }
        assertEquals("duplicate module URL: p.rego", e.message)
    }

    @Test
    fun `two manifests at the same path are an error, as in OPA`() {
        val e = assertThrows<BundleException> { Bundle.read(ByteArrayInputStream(archive(".manifest" to "{}", ".manifest" to "{}"))) }
        assertEquals("bundle contains multiple manifest files: \".manifest\" and \".manifest\"", e.message)
    }

    /** OPA reads the files in the order of the archive. Thus it reads the first manifest before it finds the second. */
    @Test
    fun `a bad first manifest is an error before a second manifest, as in OPA`() {
        val e = assertThrows<BundleException> { Bundle.read(ByteArrayInputStream(archive(".manifest" to """{"revision": 5}""", ".manifest" to "{}"))) }
        assertEquals("bundle load failed on manifest decode: json: cannot unmarshal number into Go struct field Manifest.revision of type string", e.message)
    }

    private fun wasmManifest(roots: String, vararg entries: Pair<String, String>) =
        """{$roots"wasm": [${entries.joinToString { (entrypoint, module) -> """{"entrypoint": "$entrypoint", "module": "$module"}""" }}]}"""

    /** The `opa inspect` command of OPA 1.23.0 gives these messages. */
    private fun wasmError(vararg files: Pair<String, String>) = assertThrows<BundleException> { Bundle.read(ByteArrayInputStream(archive(*files))) }.message

    /** OPA uses the name of the tar entry with no change: `policy.wasm` is not `/policy.wasm`. */
    @Test
    fun `a wasm entry of the manifest must name a wasm module of the bundle, as in OPA`() {
        Bundle.read(ByteArrayInputStream(archive("/policy.wasm" to "x", ".manifest" to wasmManifest("", "p/a" to "/policy.wasm"))))
        Bundle.read(ByteArrayInputStream(archive("./x/policy.wasm" to "x", ".manifest" to wasmManifest("", "p/a" to "./x/policy.wasm"))))
        assertEquals(
            "manifest references wasm module '/policy.wasm' but the module file does not exist",
            wasmError("policy.wasm" to "x", ".manifest" to wasmManifest("", "p/a" to "/policy.wasm")),
        )
        assertEquals(
            "manifest references wasm module 'other.wasm' but the module file does not exist",
            wasmError("other.wasm" to "x", ".manifest" to wasmManifest("", "p/a" to "other.wasm")),
        )
    }

    @Test
    fun `the entrypoint of a wasm entry must be under a root, as in OPA`() {
        Bundle.read(ByteArrayInputStream(archive("policy.wasm" to "x", ".manifest" to wasmManifest(""""roots": ["p/a"], """, "p/a/b" to "policy.wasm"))))
        for (entrypoint in listOf("p", "p/ab", "/p/a/b")) assertEquals(
            "manifest roots [p/a] do not permit '$entrypoint' entrypoint for wasm module 'policy.wasm'",
            wasmError("policy.wasm" to "x", ".manifest" to wasmManifest(""""roots": ["p/a"], """, entrypoint to "policy.wasm")),
        )
    }

    @Test
    fun `two wasm entries with the same entrypoint are an error, as in OPA`() {
        assertEquals(
            "entrypoint 'p/a' cannot be used by more than one wasm module",
            wasmError("policy.wasm" to "x", "x/policy.wasm" to "y", ".manifest" to wasmManifest("", "p/a" to "policy.wasm", "p/a" to "x/policy.wasm")),
        )
    }

    /** OPA reads each entrypoint as a path with URL escapes, for example `p/a%2Fb`. */
    @Test
    fun `an entrypoint with a bad URL escape is an error, as in OPA`() {
        Bundle.read(ByteArrayInputStream(archive("policy.wasm" to "x", ".manifest" to wasmManifest("", "p/a%2Fb" to "policy.wasm"))))
        for ((entrypoint, escape) in listOf("p/%zz" to "%zz", "p/%" to "%", "%4/p" to "%4")) assertEquals(
            "failed to parse wasm module entrypoint '$entrypoint': invalid URL escape \"$escape\"",
            wasmError("policy.wasm" to "x", ".manifest" to wasmManifest("", entrypoint to "policy.wasm")),
        )
    }

    /** `opa build -t wasm` writes the paths `/policy.wasm` and `/.manifest`. A bundle directory gives the path `/policy.wasm`. */
    @Test
    fun `a bundle keeps its wasm modules and writes them again`(@TempDir dir: Path) {
        val wasm = byteArrayOf(0, 97, 115, 109, -1)
        val manifest = wasmManifest("", "p/a" to "/policy.wasm").toByteArray()
        val archive = ByteArrayOutputStream().also { BundleArchive.write(listOf("/policy.wasm" to wasm, "/.manifest" to manifest), it) }.toByteArray()
        val bundle = Bundle.read(ByteArrayInputStream(archive))
        assertEquals(listOf(WasmModule(wasm)), bundle.wasmModules["/policy.wasm"])
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
        dir.resolve("policy.wasm").writeBytes(wasm)
        dir.resolve(".manifest").writeBytes(manifest)
        assertEquals(bundle, Bundle.read(dir))
    }

    /** `opa build -b` reads both entries, and writes both entries again. */
    @Test
    fun `a bundle keeps two wasm modules at the same path, as OPA does`() {
        val manifest = wasmManifest("", "p/a" to "/policy.wasm").toByteArray()
        val one = byteArrayOf(0, 97, 115, 109)
        val two = byteArrayOf(1, 2)
        val archive = ByteArrayOutputStream().also { BundleArchive.write(listOf("/policy.wasm" to one, "/policy.wasm" to two, "/.manifest" to manifest), it) }.toByteArray()
        val bundle = Bundle.read(ByteArrayInputStream(archive))
        assertEquals(listOf(WasmModule(one), WasmModule(two)), bundle.wasmModules["/policy.wasm"])
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }
}
