package rego4k.bench

import rego4k.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Turns each OPA conformance case that expects a result into a benchmark case: the case's modules plus
 * `package __bench` with `__q contains {<bindings>} if { <query> }`, so every engine evaluates the same
 * rule. Then compiles each case to wasm with `opa build -t wasm -e __bench/__q`.
 *
 * Output: build/bench/cases/NNNN/{policy/(rego files), data.json, input.json?, policy.wasm?} and build/bench/cases.json.
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    val opa = File(args.toolsDir, "opa").absolutePath
    val casesDir = File(args.benchDir, "cases").apply { deleteRecursively(); mkdirs() }
    val engine = RegoEngine()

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

        val vars = want!!.flatMap { it.keys }.distinct()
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
            "dir" to Str("cases/$n"), "expected" to expected, "sortBindings" to Bool(sort), "hasInput" to Bool(input != null),
        )
    }

    // Build wasm in parallel; a case that fails to build is still benchmarked on the other engines.
    val pool = Executors.newFixedThreadPool(Runtime.getRuntime().availableProcessors())
    val buildErrors = java.util.concurrent.ConcurrentHashMap<String, String>()
    for (e in manifest) pool.execute {
        val dir = File(args.benchDir, ((e as Obj)["dir"] as Str).value)
        val p = ProcessBuilder(opa, "build", "-t", "wasm", "-e", ENTRYPOINT, "-o", "bundle.tar.gz", "policy")
            .directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor() == 0) {
            val x = ProcessBuilder("tar", "-xzf", "bundle.tar.gz", "/policy.wasm").directory(dir).redirectErrorStream(true).start()
            x.inputStream.readAllBytes()
            if (x.waitFor() != 0) buildErrors[dir.name] = "no policy.wasm in bundle"
            File(dir, "bundle.tar.gz").delete()
        } else buildErrors[dir.name] = out.lineSequence().firstOrNull { it.isNotBlank() } ?: "opa build failed"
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
