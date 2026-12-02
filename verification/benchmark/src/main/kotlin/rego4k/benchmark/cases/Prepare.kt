package rego4k.benchmark.cases

import rego4k.benchmark.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.yaml.yaml
import rego4k.*
import rego4k.builtins.Builtins
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Makes a benchmark case from each OPA conformance case that expects a result. The benchmark case has the
 * modules of the conformance case and `package __bench` with `__q contains {<bindings>} if { <query> }`.
 * Thus all engines evaluate the same rule.
 *
 * Then the program compiles each case to wasm with `opa build -t wasm -e __bench/__q`. It makes one
 * unoptimised build and one build with `-O=1`.
 *
 * Output: build/bench/cases/NNNN/{policy/(rego files), data.json, input.json?, policy.wasm?, policy-O1.wasm?} and build/bench/cases.json.
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val opa = File(args.toolsDir, "opa").absolutePath
    val casesDir = File(args.benchDir, "cases").apply { deleteRecursively(); mkdirs() }
    val engine = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)

    val suite = loadSuite(args.suiteDir)
    val skipped = HashMap<String, Int>()
    fun skip(why: String) { skipped.merge(why, 1, Int::plus) }

    val manifest = mutableListOf<Value>()
    for (c in suite) {
        @Suppress("UNCHECKED_CAST")
        val want = c["want_result"] as List<Map<String, Any?>>?
        when {
            c["want_error"] != null || c["want_error_code"] != null -> { skip("expects an error"); continue }
            want == null -> { skip("no expected result"); continue }
        }
        val n = manifest.size.toString().padStart(4, '0')
        val dir = File(casesDir, n)
        val policy = File(dir, "policy").apply { mkdirs() }
        @Suppress("UNCHECKED_CAST")
        val modules = (c["modules"] as List<String>?) ?: emptyList()
        modules.forEachIndexed { i, m -> File(policy, "test-$i.rego").writeText(m) }

        val vars = want.flatMap { it.keys }.distinct()
        val head = if (vars.isEmpty()) "true" else vars.joinToString(", ", "{", "}") { "\"$it\": $it" }
        File(policy, "__bench.rego").writeText("package __bench\n\n__q contains $head if {\n${c["query"]}\n}\n")

        File(dir, "data.json").writeText(json(c["data"]?.let { yamlToValue(it) } ?: Obj.EMPTY))
        val input: Value? = try {
            when {
                c["input_term"] != null -> engine.evalTerm(c["input_term"] as String)
                c.containsKey("input") -> yamlToValue(c["input"])
                else -> null
            }
        } catch (e: RegoException) { null }
        input?.let { File(dir, "input.json").writeText(json(it)) }

        val sort = c["sort_bindings"] == true
        val expected = normalize(SetV(want.map { row -> Obj(row.map { (k, v) -> Str(k) to yamlToValue(v) }) }.toSet()), sort)
        manifest += Obj.of(
            "id" to Str(c["__id"] as String), "note" to Str(c["note"] as String), "category" to Str(c["__category"] as String),
            "dir" to Str("cases/$n"), "expected" to expected, "sortBindings" to Bool(sort),
        )
    }

    // Build the wasm files in parallel. If the build of a case fails, the benchmark still times that case on the other engines.
    val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors())
    val buildErrors = java.util.concurrent.ConcurrentHashMap<String, String>()
    // Each case has two wasm builds: unoptimised (policy.wasm) and -O=1 (policy-O1.wasm). -O=1 does partial
    // evaluation against the data. Thus the data goes into that build, as it does in a bundle.
    fun build(dir: File, wasm: String, vararg extra: String): String? {
        val bundle = "bundle-$wasm.tar.gz"
        val p = ProcessBuilder(listOf(opa, "build", "-t", "wasm", "-e", ENTRYPOINT, "-o", bundle) + extra)
            .directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor() != 0) return out.lineSequence().firstOrNull { it.isNotBlank() } ?: "opa build failed"
        val x = ProcessBuilder("tar", "-xzOf", bundle, "/policy.wasm").directory(dir).redirectOutput(File(dir, wasm)).start()
        val ok = x.waitFor() == 0 && File(dir, wasm).length() > 0
        File(dir, bundle).delete()
        return if (ok) null else "no policy.wasm in bundle"
    }
    for (e in manifest) pool.execute {
        val dir = File(args.benchDir, ((e as Obj)["dir"] as Str).value)
        build(dir, "policy.wasm", "policy")?.let { buildErrors[dir.name] = it }
        build(dir, "policy-O1.wasm", "-O=1", "policy", "data.json")?.let { buildErrors[dir.name + " -O=1"] = it }
    }
    pool.shutdown(); pool.awaitTermination(1, TimeUnit.HOURS)

    File(args.benchDir, "cases.json").writeText(json(Arr(manifest)))
    File(args.benchDir, "prepare.json").writeText(json(Obj.of(
        "suiteCases" to Num(suite.size), "benchCases" to Num(manifest.size),
        "skipped" to Obj(skipped.map { (k, v) -> Str(k) to Num(v) }),
        "wasmBuildErrors" to Obj(buildErrors.map { (k, v) -> Str(k) to Str(v) }),
    )))
    println("suite: ${suite.size} cases; benchmark cases: ${manifest.size}; skipped: $skipped; wasm build failures: ${buildErrors.size}")
}
