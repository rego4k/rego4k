package rego4k

import rego4k.yaml.yaml
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.builtins.Builtins
import rego4k.compiler.compiled.RuleNode
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.tracers.TraceChecker
import java.io.File

/** Runs the OPA cases whose note matches `args[1]`. Prints the compiled rules and the results. */
@Suppress("UNCHECKED_CAST")
fun main(args: Array<String>) {
    val root = File(args[0])
    val pattern = Regex(args[1])
    val engine = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)
    root.walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }.forEach { f ->
        val doc = Load(LoadSettings.builder().build()).loadFromString(f.readText()) as Map<String, Any?>
        for (c in doc["cases"] as List<Map<String, Any?>>) {
            val note = c["note"] as String
            if (!pattern.containsMatchIn(note)) continue
            println("=== $note (${f.name})")
            println("query: ${c["query"]}")
            try {
                val compiled = engine.compile((c["modules"] as List<String>? ?: emptyList()).mapIndexed { i, m -> RegoFileName("m$i.rego") to RegoFile(m) }.toMap())
                fun dump(n: RuleNode, path: String) {
                    n.rules.forEach { r -> r.elseChain.forEach { println("  rule $path suffix=${r.suffix} head=${it.head}\n     body=${it.body}") } }
                    n.children.forEach { (k, v) -> dump(v, "$path.$k") }
                }
                dump(compiled.compiled.root, "data")
                val tc = OpaConformanceTest()
                val m = OpaConformanceTest::class.java.getDeclaredMethod("check", Map::class.java, Rego::class.java, TraceChecker::class.java)
                m.isAccessible = true
                m.invoke(tc, c, engine, null)
                println("PASS")
            } catch (e: Throwable) {
                val cause = (e as? java.lang.reflect.InvocationTargetException)?.targetException ?: e
                println("FAIL: $cause")
                cause.stackTrace.take(12).forEach { println("    at $it") }
            }
        }
    }
}
