package rego4k.caches

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openjdk.jol.info.GraphLayout
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.impure.impure
import rego4k.provided.provided
import rego4k.stdlib.stdlib
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.yaml.yaml
import java.io.File
import kotlin.math.sqrt

/**
 * Compares the estimated size of a compiled policy (`CacheStatistics.bytes`) with its real retained size. JOL (Java
 * Object Layout) measures the real size: the size of each object that the `CompiledPolicy` and the rule indexes of a
 * `Rego.Policy` reach. The policies are the distinct sets of modules of OPA's conformance suite that compile.
 * `PolicySizes.kt` in core gives the results.
 */
class OpaPolicySizeTest {
    private val rego = Rego(Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml)

    @Test
    fun `the estimate tracks the real size`() {
        // Without this property, JOL cannot read the fields of a lambda, for example in a rule index.
        System.setProperty("jol.magicFieldOffset", "true")
        val sizes = policies().mapNotNull { modules ->
            val cache = RegoCache()
            val policy = try { Rego(rego.builtins, cache = cache).compile(modules) } catch (_: RegoException) { return@mapNotNull null }
            cache.statistics.bytes.toDouble() to realBytes(policy).toDouble()
        }
        val ratios = sizes.map { (estimate, real) -> estimate / real }
        val correlation = correlation(sizes)
        println("${sizes.size} policies of ${sizes.minOf { it.second }} to ${sizes.maxOf { it.second }} bytes: " +
            "correlation $correlation, estimate / real size ${ratios.min()} to ${ratios.max()}")
        assertTrue(sizes.size > 2000, "${sizes.size} policies")
        assertTrue(correlation > 0.98, "correlation $correlation")
        assertTrue(ratios.min() > 0.3 && ratios.max() < 2.2, "estimate / real size ${ratios.min()} to ${ratios.max()}")
    }

    /** The distinct sets of modules of the cases of the suite, with at least one module. */
    private fun policies(): List<Map<RegoFileName, RegoFile>> {
        val yaml = rego.compileModules(emptyList())
        return File(System.getProperty("opa.tests.dir")).walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }
            .flatMap { file -> ((yaml.eval("yaml.unmarshal(input)", Str(file.readText())) as Obj)["cases"] as Arr).items }
            .map { case -> ((case as Obj)["modules"] as? Arr)?.items.orEmpty().map { (it as Str).value } }
            .filter { it.isNotEmpty() }.distinct()
            .map { sources -> sources.withIndex().associate { (i, source) -> RegoFileName("test-$i.rego") to RegoFile(source) } }
            .toList()
    }

    /** The size of the objects that the compiled policy and the rule indexes of [policy] reach. */
    private fun realBytes(policy: Rego.Policy): Long {
        val ruleIndexes = Rego.Policy::class.java.getDeclaredField("ruleIndexes").apply { isAccessible = true }.get(policy)
        return GraphLayout.parseInstance(policy.compiled, ruleIndexes).totalSize()
    }

    /** The Pearson correlation of the first and the second values of [pairs]. */
    private fun correlation(pairs: List<Pair<Double, Double>>): Double {
        val meanX = pairs.sumOf { it.first } / pairs.size
        val meanY = pairs.sumOf { it.second } / pairs.size
        val covariance = pairs.sumOf { (x, y) -> (x - meanX) * (y - meanY) }
        return covariance / sqrt(pairs.sumOf { (x, _) -> (x - meanX) * (x - meanX) } * pairs.sumOf { (_, y) -> (y - meanY) * (y - meanY) })
    }
}
