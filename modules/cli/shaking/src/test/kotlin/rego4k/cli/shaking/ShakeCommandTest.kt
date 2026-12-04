package rego4k.cli.shaking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.encodings.JsonReader
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.writeText
import rego4k.re2.Re2Engine

/** `rego4k shake` writes the shaken bundle, prints the dry run, and gives the shaken bundle to `opa build -t wasm`. */
class ShakeCommandTest {
    @TempDir
    lateinit var dir: Path

    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
    private val cli = Cli(shakingCommands(rego))
    private val bundle by lazy { dir.resolve("bundle").toString() }

    /** A bundle with a decision `authz/allow`, a library with a rule that it does not call, and a module that it does not reach. */
    @BeforeEach
    fun writeBundle() {
        fun write(path: String, text: String) = dir.resolve("bundle/$path").also { it.parent.createDirectories() }.writeText(text)
        write("authz/policy.rego", "package authz\n\nimport data.lib.roles\n\nallow if roles.is_admin(input.user)\n\nunused := 1\n")
        write("lib/roles.rego", "package lib.roles\n\nis_admin(user) if user in data.roles.admins\n\ncan_audit(user) if user in data.roles.auditors\n")
        write("lib/time.rego", "package lib.time\n\nnow := time.now_ns()\n")
        write("roles/data.json", """{"admins": ["alice"], "auditors": ["bob"]}""")
    }

    private class Run(val exitCode: Int, val out: String, val err: String)

    private fun run(vararg args: String): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = cli.run(args.toList(), Console(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0))))
        return Run(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    @Test
    fun `the shaken bundle has only what the entrypoint reaches`() {
        val output = dir.resolve("shaken.tar.gz")
        val run = run("shake", "-e", "authz/allow", "-o", output.toString(), bundle)
        assertEquals(0, run.exitCode, run.err)
        val shaken = Bundle.read(output)
        assertEquals(setOf(RegoFileName("authz/policy.rego"), RegoFileName("lib/roles.rego")), shaken.modules.keys)
        assertEquals("package lib.roles\n\nis_admin(user) if user in data.roles.admins\n", shaken.modules.getValue(RegoFileName("lib/roles.rego")).source)
        assertEquals(Bool.TRUE, shaken.compile(rego).eval("data.authz.allow", Obj.of("user" to Str("alice")), shaken.data(rego)))
    }

    @Test
    fun `the dry run prints the lines of each file, the counts and the builtins`() {
        val run = run("shake", "--dry-run", "-e", "authz/allow", bundle)
        assertEquals(0, run.exitCode, run.err)
        assertEquals(
            """
            authz/policy.rego: 5 kept, 2 deleted, 0 added
              package authz

              import data.lib.roles

              allow if roles.is_admin(input.user)
            -
            - unused := 1
            lib/roles.rego: 3 kept, 2 deleted, 0 added
              package lib.roles

              is_admin(user) if user in data.roles.admins
            -
            - can_audit(user) if user in data.roles.auditors
            lib/time.rego: removed, 3 deleted
            - package lib.time
            -
            - now := time.now_ns()
            roles/data.json: 0 kept, 1 deleted, 3 added
            - {"admins": ["alice"], "auditors": ["bob"]}
            + {
            +   "admins": ["alice"]
            + }
            8 lines kept, 8 deleted, 3 added. 3 files kept, 1 removed.
            builtins: internal.member_2

            """.trimIndent(),
            run.out,
        )
        assertTrue(!Path.of("shaken.tar.gz").exists())
    }

    @Test
    fun `the dry run as JSON has the counts, the removed files and the lines`() {
        val run = run("shake", "--dry-run", "-f", "json", "-e", "authz/allow", bundle)
        assertEquals(0, run.exitCode, run.err)
        val json = JsonReader.parse(run.out) as Obj
        assertEquals(Arr(Str("authz/allow")), json["entrypoints"])
        assertEquals(Arr(Str("internal.member_2")), json["builtins"])
        assertEquals(Obj.of("keptLines" to Num(8), "deletedLines" to Num(8), "addedLines" to Num(3), "keptFiles" to Num(3), "removedFiles" to Num(1)), json["counts"])
        assertEquals(Arr(Str("lib/time.rego")), json["removedFiles"])
        val time = (json["files"] as Arr).toList().map { it as Obj }.single { it["path"] == Str("lib/time.rego") }
        assertEquals(Obj.of("change" to Str("deleted"), "text" to Str("package lib.time"), "row" to Num(1)), (time["lines"] as Arr).toList().first())
        assertEquals(null, time["shaken"])
    }

    @Test
    fun `with --wasm, opa builds the wasm modules of the shaken bundle`() {
        val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa").absoluteFile
        assumeTrue(opa.canExecute(), "no opa binary")
        val output = dir.resolve("wasm.tar.gz")
        val run = run("shake", "--wasm", "--opa", opa.path, "-e", "authz/allow", "-o", output.toString(), bundle)
        assertEquals(0, run.exitCode, run.err)
        val shaken = Bundle.read(output)
        assertEquals(setOf(RegoFileName("authz/policy.rego"), RegoFileName("lib/roles.rego")), shaken.modules.keys)
        assertEquals(listOf("authz/allow"), shaken.manifest?.wasmEntrypoints)
        assertEquals(1, shaken.wasmModules.size)
    }

    @Test
    fun `an entrypoint with no rules, a missing bundle or a missing opa binary is an error`() {
        assertEquals("error: the bundle has no rules and no data at the entrypoint authz/deny\n", run("shake", "-e", "authz/deny", bundle).err)
        assertEquals("error: no such file: ${dir.resolve("missing")}\n", run("shake", "-e", "authz/allow", dir.resolve("missing").toString()).err)
        val opa = run("shake", "--wasm", "--opa", dir.resolve("no-opa").toString(), "-e", "authz/allow", "-o", dir.resolve("o.tar.gz").toString(), bundle)
        assertEquals(1, opa.exitCode)
        assertTrue(opa.err.startsWith("error: "), opa.err)
    }

    @Test
    fun `an error of the command line prints the usage`() {
        for ((args, error) in listOf(
            listOf("shake", bundle) to "give at least one entrypoint with -e",
            listOf("shake", "-e", "authz/allow") to "expected one bundle",
            listOf("shake", "-f", "json", "-e", "authz/allow", bundle) to "--format needs --dry-run",
            listOf("shake", "--dry-run", "--wasm", "-e", "authz/allow", bundle) to "--dry-run writes no bundle, so it cannot occur with --wasm or --output",
            listOf("shake", "--opa", "opa", "-e", "authz/allow", bundle) to "--opa needs --wasm",
        )) {
            val run = run(*args.toTypedArray())
            assertEquals(1, run.exitCode, args.toString())
            assertEquals("Error: $error", run.err.lines().first(), args.toString())
        }
    }
}
