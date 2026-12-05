package rego4k.cli.server

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.cli.Console
import rego4k.encodings.JsonReader
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.InputSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.DecisionVerifier
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.nio.file.Path
import java.time.Duration
import kotlin.io.path.createDirectories
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * `rego4k run --server` serves OPA's REST API and the modules that its flags choose, on a free port. The tests send
 * requests over HTTP. The bundle is the bundle of the tests of `rego4k-server-policies`, and the keys are the keys of
 * the tests of `rego4k-signing-verifier`.
 */
class RunCommandTest {
    @TempDir
    lateinit var dir: Path

    private val bundle = "../../server/policies/src/test/kotlin/rego4k/server/bundle"
    private val certificates = "../../signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates"
    private val alice = """{"input": {"user": "alice"}}"""

    private fun certificate(name: String) = Path.of("$certificates/$name").readText()

    @Test
    fun `the server has OPA's REST API, and no other module without a flag`() {
        RunningServer("-b", bundle).use { server ->
            assertEquals("""{"result":true}""", server.post("/v1/data/authz/allow", alice).body())
            assertEquals(404, server.post("/v1/signed/data/authz/allow", alice).statusCode())
            assertEquals(404, server.get("/debugger/").statusCode())
            assertEquals(404, server.get("/v1/shaking?entrypoint=authz/allow").statusCode())
            assertEquals(404, server.get("/openapi").statusCode())
        }
    }

    @Test
    fun `the flags of rego4k add the debugger, the tree shaking, the docs and the signed decisions with a signed input`() {
        val chain = dir.resolve("chain.pem").also { it.writeText(certificate("leaf.pem") + certificate("intermediate.pem")) }
        RunningServer(
            "-b", bundle, "--with-debugger", "--with-shaking", "--with-docs",
            "--signing-key", "$certificates/leaf.key", "--signing-algorithm", "ES256", "--signing-chain", chain.toString(), "--signing-key-id", "decisions",
            "--upstream-key", "billing=$certificates/tls-leaf.pem", "--upstream-algorithm", "ES256",
        ).use { server ->
            assertEquals(200, server.get("/debugger/").statusCode())
            assertEquals(200, server.get("/shaking/?entrypoint=authz/allow").statusCode())
            assertEquals(200, server.get("/openapi").statusCode())
            val dryRun = JsonReader.parse(server.get("/v1/shaking?entrypoint=authz/allow").body()) as Obj
            assertEquals(Str("default"), dryRun["bundle"])

            // The signed input is required, because the command line has an upstream trust.
            assertEquals(400, server.post("/v1/signed/data/authz/allow", alice).statusCode())
            val upstream = InputSigner(SigningKey("billing", Key(certificate("tls-leaf.key"), SignatureAlgorithm.ES256), null))
            val signedInput = upstream.sign(Query.Entrypoint("authz/allow"), Obj.of("user" to Str("alice")))
            val response = server.post("/v1/signed/data/authz/allow", """{"input": {"user": "alice"}, "signedInput": $signedInput}""")
            assertEquals(200, response.statusCode(), response.body())

            val upstreams = Trust.Keys(mapOf("billing" to Key(certificate("tls-leaf.pem"), SignatureAlgorithm.ES256)))
            val decision = DecisionVerifier(Trust.Authorities(certificate("root.pem"), SignatureAlgorithm.ES256), upstreams).verify(response.body())
            assertEquals(Bool.TRUE, decision.output)
            assertEquals(Principal("rego4k", "unauthenticated"), decision.principal)
            assertEquals("billing", decision.signedInput?.signer?.keyId)
        }
    }

    @Test
    fun `the flags of the values allow the input and the policy source, with the input by default, and never the data without its flag`() {
        RunningServer(
            "-b", bundle, "--signing-key", "$certificates/leaf.key", "--signing-algorithm", "ES256", "--signing-key-id", "decisions",
            "--allow-input-in-attestations", "--dangerously-allow-policy-in-attestations", "--include-in-attestations", "input",
        ).use { server ->
            val verifier = DecisionVerifier(Trust.Keys(mapOf("decisions" to Key(certificate("leaf.pem"), SignatureAlgorithm.ES256))))
            assertEquals(setOf(Inclusion.INPUT), verifier.verify(server.post("/v1/signed/data/authz/allow", alice).body()).included.items)
            val both = server.post("/v1/signed/data/authz/allow?include=input,policy", alice)
            assertEquals(setOf(Inclusion.INPUT, Inclusion.POLICY), verifier.verify(both.body()).included.items)
            val data = server.post("/v1/signed/data/authz/allow?include=data", alice)
            assertEquals(400, data.statusCode())
            assertTrue(data.body().contains("the server does not include data in a signed decision")) { data.body() }
        }
    }

    @Test
    fun `without --bundle, the paths are policy files, as OPA's loader reads them`() {
        val policies = dir.resolve("policies").createDirectories()
        policies.resolve("authz.rego").writeText("package authz\n\nallow if input.user in data.users.admins\n")
        policies.resolve("users").createDirectories().resolve("data.json").writeText("""{"admins": ["alice"]}""")
        RunningServer(policies.toString()).use { server ->
            assertEquals("""{"result":true}""", server.post("/v1/data/authz/allow", alice).body())
            assertEquals("""{"result":{"admins":["alice"]}}""", server.get("/v1/data/users").body())
        }
    }

    @Test
    fun `a bundle with a name is at the paths of the bundles`() {
        RunningServer("-b", "billing=$bundle").use { server ->
            assertEquals("""{"result":true}""", server.post("/bundles/billing/v1/data/authz/allow", alice).body())
            assertEquals("""{"result":{}}""", server.get("/v1/data").body())
        }
    }

    @Test
    fun `with --watch, the server serves a policy after a change of its file`() {
        val policy = dir.resolve("policy.rego").also { it.writeText("package p\n\nx := 1\n") }
        RunningServer("--watch", policy.toString()).use { server ->
            assertEquals("""{"result":1}""", server.get("/v1/data/p/x").body())
            policy.writeText("package p\n\nx := 2\n")
            val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
            while (server.get("/v1/data/p/x").body() != """{"result":2}""") {
                assertTrue(System.nanoTime() < deadline, "the server did not reload the policy")
                Thread.sleep(100)
            }
        }
    }

    @Test
    fun `with --budget-steps and --budget-time, an evaluation stops at its budget`() {
        val policy = dir.resolve("policy.rego").also { it.writeText("package p\n\nsmall := count(numbers.range(1, 10))\n\nlarge := count([x | some x in numbers.range(1, 100000)])\n") }
        RunningServer("--budget-steps", "1000", "--budget-time=10s", policy.toString()).use { server ->
            assertEquals("""{"result":10}""", server.get("/v1/data/p/small").body())
            val stopped = server.get("/v1/data/p/large")
            assertEquals(500, stopped.statusCode(), stopped.body())
            assertTrue("the evaluation used more than 1000 steps" in stopped.body(), stopped.body())
        }
        RunningServer(policy.toString()).use { server ->
            assertEquals("""{"result":100000}""", server.get("/v1/data/p/large").body())
        }
    }

    @Test
    fun `the Query API refuses http_send, and --dangerously-allow-unsafe-queries lets a client call it`() {
        RunningServer("-b", bundle).use { server ->
            val refused = server.post("/v1/query", """{"query": "http.send({\"method\": \"get\", \"url\": \"http://127.0.0.1:1\"})"}""")
            assertEquals(400, refused.statusCode(), refused.body())
            assertTrue("rego_type_error" in refused.body()) { refused.body() }
        }
        RunningServer("-b", bundle, "--dangerously-allow-unsafe-queries").use { server ->
            // The opt-out accepts the query. The request goes to the server's own /health, so no request leaves the host.
            val query = """{"query": "x := http.send({\"method\": \"get\", \"url\": \"http://localhost:${server.port}/health\"}).status_code"}"""
            val accepted = server.post("/v1/query", query)
            assertEquals(200, accepted.statusCode(), accepted.body())
            assertEquals("""{"result":[{"x":200}]}""", accepted.body())
        }
    }

    /** The exit code and the errors of a command line that does not start a server. */
    private fun failed(vararg args: String): Pair<Int, String> {
        val err = ByteArrayOutputStream()
        val console = Console(PrintStream(ByteArrayOutputStream(), true), PrintStream(err, true, Charsets.UTF_8), ByteArrayInputStream(ByteArray(0)))
        return RunningServer.CLI.run(args.toList(), console) to err.toString(Charsets.UTF_8).lines().first()
    }

    @Test
    fun `an error of the command line prints the usage, and a path that cannot be read is an error`() {
        for ((args, error) in listOf(
            listOf("run", bundle) to "Error: not supported by rego4k: run without --server. rego4k has no REPL",
            listOf("run", "-s", "--tls-cert-file", "cert.pem", bundle) to "Error: not supported by rego4k: --tls-cert-file",
            listOf("run", "-s", "-l", "debug", bundle) to "Error: not supported by rego4k: --log-level",
            listOf("run", "-s", "--addr", "unix:///tmp/opa.sock", bundle) to "Error: not supported by rego4k: a UNIX domain socket in --addr",
            listOf("run", "-s", "--addr", "localhost", bundle) to "Error: the value of --addr is [<host>]:<port>: localhost",
            listOf("run", "-s", "-a", ":8181", "-a", ":8182", bundle) to "Error: rego4k listens on one address: give --addr one time",
            listOf("run", "-s", "-b", bundle, bundle) to "Error: rego4k serves one default bundle: give the other bundles a name, <name>=<path>",
            listOf("run", "-s", "billing=$bundle") to "Error: a bundle with a name, <name>=<path>, needs --bundle",
            listOf("run", "-s", "--signed-input", "required", "-b", bundle) to "Error: --signed-input=required needs --upstream-key or --upstream-authority",
            listOf("run", "-s", "--upstream-key", "a=$certificates/tls-leaf.pem", "--upstream-algorithm", "ES256", "-b", bundle) to
                "Error: --upstream-key, --upstream-authority and --signed-input need --signing-key",
            listOf("run", "-s", "--allow-input-in-attestations", "-b", bundle) to
                "Error: --allow-input-in-attestations, --dangerously-allow-policy-in-attestations, --dangerously-allow-data-in-attestations, --dangerously-allow-calls-in-attestations and --include-in-attestations need --signing-key",
            listOf("run", "-s", "--signing-key", "$certificates/leaf.key", "--signing-algorithm", "ES256", "--include-in-attestations", "data", "-b", bundle) to
                "Error: --include-in-attestations=data needs --dangerously-allow-data-in-attestations",
            listOf("run", "-s", "--signing-key", "$certificates/leaf.key", "--signing-algorithm", "ES256", "--include-in-attestations", "input", "-b", bundle) to
                "Error: --include-in-attestations=input needs --allow-input-in-attestations",
            listOf("run", "-s", "--budget-time", "2", "-b", bundle) to "Error: the value of --budget-time is a duration, for example 2s or 500ms: 2",
            listOf("run", "-s", "--budget-time=-1s", "-b", bundle) to "Error: the value of --budget-time must be positive: -1s",
            listOf("run", "-s", "--budget-steps", "many", "-b", bundle) to "Error: the value of --budget-steps is a whole number, for example 100000: many",
            listOf("run", "-s", "--budget-steps=0", "-b", bundle) to "Error: the value of --budget-steps must be positive: 0",
            listOf("run", "-s", "-b", dir.resolve("missing").toString()) to "error: no such file: ${dir.resolve("missing")}",
        )) {
            val (code, first) = failed(*args.toTypedArray())
            assertEquals(1, code, args.toString())
            assertEquals(error, first, args.toString())
        }
    }

    @Test
    fun `the address can name all the interfaces`() {
        val port = java.net.ServerSocket(0).use { it.localPort }
        val thread = Thread {
            RunningServer.CLI.run(listOf("run", "-s", "-a", ":$port", "-b", bundle), Console(PrintStream(ByteArrayOutputStream()), PrintStream(ByteArrayOutputStream()), ByteArrayInputStream(ByteArray(0))))
        }.also { it.start() }
        try {
            val deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos()
            while (true) {
                val result = runCatching { java.net.Socket("127.0.0.1", port).close() }
                if (result.isSuccess) break
                assertTrue(System.nanoTime() < deadline, "the server did not start")
                Thread.sleep(20)
            }
        } finally {
            thread.interrupt()
            thread.join()
        }
    }
}
