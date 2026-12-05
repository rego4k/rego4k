package rego4k.cli.decisionsigning

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.encodings.JsonReader
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText
import rego4k.re2.Re2Engine

/**
 * The commands sign an input as an upstream, sign a decision that holds it, verify the whole chain, and reproduce the
 * decision. The keys and the certificates are the ones of the tests of `rego4k-signing-verifier`: `root.pem` issued
 * `intermediate.pem`, which issued `leaf.pem` and `tls-leaf.pem`.
 */
class DecisionSigningCommandsTest {
    @TempDir
    lateinit var dir: Path

    private val certificates = "../../signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates"
    private val bundle = "../../server/policies/src/test/kotlin/rego4k/server/bundle"
    private val cli = Cli(decisionSigningCommands(Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib)))

    /** The exit code, the output and the errors of the command line [args]. */
    private class Run(val exitCode: Int, val out: String, val err: String)

    private fun run(vararg args: String): Run {
        val out = ByteArrayOutputStream()
        val err = ByteArrayOutputStream()
        val code = cli.run(args.toList(), Console(PrintStream(out, true, Charsets.UTF_8), PrintStream(err, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0))))
        return Run(code, out.toString(Charsets.UTF_8), err.toString(Charsets.UTF_8))
    }

    private fun file(name: String, text: String): String = dir.resolve(name).also { it.writeText(text) }.toString()

    private val input by lazy { file("input.json", """{"user": "alice"}""") }
    private val chain by lazy { file("chain.pem", Path.of("$certificates/leaf.pem").readText() + Path.of("$certificates/intermediate.pem").readText()) }
    private val signingKey by lazy {
        arrayOf("--signing-key", "$certificates/leaf.key", "--signing-algorithm", "ES256", "--signing-chain", chain, "--signing-key-id", "decisions")
    }
    private val trusted = arrayOf("--trusted-authority", "$certificates/root.pem", "--trusted-algorithm", "ES256")
    private val upstreams = arrayOf("--upstream-key", "billing=$certificates/tls-leaf.pem", "--upstream-algorithm", "ES256")

    /** The signed input of the upstream `billing` for [input] at `authz/allow`, in a file. */
    private fun signedInput(): String {
        val signed = dir.resolve("signed-input.json").toString()
        val run = run("sign-input", "-i", input, "-o", signed, "--signing-key", "$certificates/tls-leaf.key", "--signing-algorithm", "ES256", "--signing-key-id", "billing", "authz/allow")
        assertEquals(0, run.exitCode, run.err)
        return signed
    }

    /** A signed decision of `authz/allow` for [input], in a file. */
    private fun signedDecision(vararg extra: String): String {
        val run = run("sign-decision", "-b", bundle, "-i", input, *signingKey, *extra, "authz/allow")
        assertEquals(0, run.exitCode, run.err)
        return file("decision.json", run.out)
    }

    @Test
    fun `a decision that holds a signed input verifies, with the whole chain, and reproduces`() {
        val decision = signedDecision("--signed-input-file", signedInput(), *upstreams)

        val verified = run("verify-decision", *trusted, *upstreams, decision)
        assertEquals(0, verified.exitCode, verified.err)
        val json = JsonReader.parse(verified.out) as Obj
        val predicate = json["decision"] as Obj
        assertEquals(Str("authz/allow"), predicate["entrypoint"])
        assertEquals(Bool.TRUE, predicate["output"])
        val chain = (json["chain"] as Arr).toList().map { it as Obj }
        assertEquals(listOf(Str("input"), Str("decision")), chain.map { it["signed"] })
        assertEquals(listOf(Str("billing"), Str("decisions")), chain.map { it["keyid"] })
        assertEquals(Arr(Str("CN=leaf"), Str("CN=intermediate")), chain[1]["certificates"])

        val reproduced = run("reproduce-decision", *trusted, "-b", bundle, "-i", input, decision)
        assertEquals(0, reproduced.exitCode, reproduced.err)
        assertEquals("reproduced: authz/allow gives true\n", reproduced.out)
    }

    @Test
    fun `without the upstream trust, the verifier warns that it did not verify the signed input`() {
        val verified = run("verify-decision", *trusted, signedDecision("--signed-input-file", signedInput(), *upstreams))
        assertEquals(0, verified.exitCode)
        assertEquals(listOf(Str("decision")), ((JsonReader.parse(verified.out) as Obj)["chain"] as Arr).toList().map { (it as Obj)["signed"] })
        assertTrue(verified.err.startsWith("warning: the decision holds a signed input"), verified.err)
    }

    @Test
    fun `a decision of a query has the solutions as its output`() {
        val run = run("sign-decision", "-b", bundle, "-i", input, *signingKey, "--query", "x := data.admins[0]")
        assertEquals(0, run.exitCode, run.err)
        val verified = run("verify-decision", *trusted, file("query.json", run.out))
        val predicate = (JsonReader.parse(verified.out) as Obj)["decision"] as Obj
        assertEquals(Arr(Obj.of("x" to Str("alice"))), predicate["output"])
    }

    @Test
    fun `a decision that another authority, a changed envelope, another input or an impure query gives is an error`() {
        val decision = signedDecision()
        val other = run("verify-decision", "--trusted-authority", "$certificates/other-root.pem", "--trusted-algorithm", "ES256", decision)
        assertEquals(1, other.exitCode)
        assertTrue(other.err.startsWith("error: no signature of the envelope verifies"), other.err)

        val changed = file("changed.json", Path.of(decision).readText().replace(Regex("\"sig\": *\""), "$0AAAA"))
        assertEquals(1, run("verify-decision", *trusted, changed).exitCode)

        val bob = file("bob.json", """{"user": "bob"}""")
        val reproduced = run("reproduce-decision", *trusted, "-b", bundle, "-i", bob, decision)
        assertEquals("error: the input is not the input of the decision\n", reproduced.err)

        val impure = run("sign-decision", "-b", bundle, "-i", input, *signingKey, "authz/loopback")
        assertEquals(1, impure.exitCode)
        assertTrue(impure.err.contains("impure builtin"), impure.err)
    }

    @Test
    fun `a signed input for another entrypoint is an error`() {
        val run = run("sign-decision", "-b", bundle, "-i", input, *signingKey, "--signed-input-file", signedInput(), *upstreams, "authz/users")
        assertEquals(1, run.exitCode)
        assertEquals("error: the signed input is for the entrypoint 'authz/allow', not for the entrypoint 'authz/users'\n", run.err)
    }

    @Test
    fun `an error of the command line prints the usage`() {
        for ((args, error) in listOf(
            listOf("sign-decision", "-i", input, *signingKey, "authz/allow") to "give the bundle with -b",
            listOf("sign-decision", "-b", bundle, "-i", input, "authz/allow") to "give --signing-key and --signing-algorithm",
            listOf("sign-decision", "-b", bundle, "-i", input, "--signing-key", "k.pem", "authz/allow") to "--signing-key needs --signing-algorithm",
            listOf("sign-decision", "-b", bundle, "-i", input, *signingKey, "--query", "x := 1", "authz/allow") to "--query cannot occur with an entrypoint",
            listOf("sign-decision", "-b", bundle, "-i", input, *signingKey, "--signed-input-file", "s.json", "authz/allow") to
                "--signed-input-file needs --upstream-key or --upstream-authority",
            listOf("sign-input", "-i", input, "--signing-chain", "c.pem", "authz/allow") to "--signing-algorithm, --signing-chain and --signing-key-id need --signing-key",
            listOf("verify-decision", "d.json") to "give --trusted-key or --trusted-authority",
            listOf("verify-decision", "--trusted-key", "k.pem", "--trusted-algorithm", "ES256", "d.json") to "the value of --trusted-key is <key id>=<PEM file>: k.pem",
            listOf("verify-decision", *trusted, "--trusted-key", "a=k.pem", "d.json") to "--trusted-key and --trusted-authority cannot occur together",
            listOf("verify-decision", "--trusted-authority", "r.pem", "d.json") to "--trusted-key and --trusted-authority need --trusted-algorithm",
            listOf("verify-decision", *trusted) to "expected one argument: <envelope>",
            listOf("verify-decision", *trusted, "--upstream-algorithm", "ES256", "d.json") to "--upstream-algorithm needs --upstream-key or --upstream-authority",
        )) {
            val run = run(*args.toTypedArray())
            assertEquals(1, run.exitCode, args.toString())
            assertEquals("Error: $error", run.err.lines().first(), args.toString())
        }
    }

    @Test
    fun `a decision with its values reproduces itself, and a decision without a value needs its flag`() {
        val all = signedDecision("--include", "input,data,policy", "--dangerously-allow-data-in-attestations", "--dangerously-allow-policy-in-attestations")
        val verified = run("verify-decision", *trusted, all)
        assertEquals(0, verified.exitCode, verified.err)
        val predicate = (JsonReader.parse(verified.out) as Obj)[Str("decision")] as Obj
        assertEquals(JsonReader.parse("""{"value": {"user": "alice"}}"""), predicate[Str("input")])
        val reproduced = run("reproduce-decision", *trusted, all)
        assertEquals(0, reproduced.exitCode, reproduced.err)
        assertEquals("reproduced: authz/allow gives true\n", reproduced.out)

        val withInput = signedDecision("--include", "input")
        assertEquals("Error: the decision does not include the policy source: give the bundle with -b", run("reproduce-decision", *trusted, withInput).err.lines().first())
        assertEquals(0, run("reproduce-decision", *trusted, "-b", bundle, withInput).exitCode)
        val hashes = signedDecision()
        assertEquals("Error: the decision does not include the input: give it with -i", run("reproduce-decision", *trusted, "-b", bundle, hashes).err.lines().first())
        val withPolicy = signedDecision("--include", "policy", "--dangerously-allow-policy-in-attestations")
        assertEquals("Error: the decision does not include the data: give the bundle with -b", run("reproduce-decision", *trusted, "-i", input, withPolicy).err.lines().first())
    }

    @Test
    fun `the data and the policy source need their dangerous flags`() {
        for ((include, error) in listOf(
            "data" to "--include=data needs --dangerously-allow-data-in-attestations",
            "policy" to "--include=policy needs --dangerously-allow-policy-in-attestations",
            "input,secrets" to "--include: 'secrets' is not an item of a decision. The items are input, data, policy, calls",
        )) {
            val run = run("sign-decision", "-b", bundle, "-i", input, *signingKey, "--include", include, "authz/allow")
            assertEquals(1, run.exitCode, include)
            assertEquals("Error: $error", run.err.lines().first(), include)
        }
    }

    @Test
    fun `the help says what can leak with each dangerous flag, and when it is safe`() {
        val help = run("sign-decision", "--help").out.lines()
        for ((flag, leak) in listOf("data" to "user lists, limits or keys in your data files", "policy" to "your rules, their exceptions")) {
            val danger = help[help.indexOfFirst { it.contains("--dangerously-allow-$flag-in-attestations") } + 1]
            assertTrue(danger.contains(leak) && danger.contains("Safe only if")) { danger }
        }
    }

    @Test
    fun `a missing file is an error`() {
        val run = run("verify-decision", *trusted, dir.resolve("missing.json").toString())
        assertEquals("error: no such file: ${dir.resolve("missing.json")}\n", run.err)
    }
}
