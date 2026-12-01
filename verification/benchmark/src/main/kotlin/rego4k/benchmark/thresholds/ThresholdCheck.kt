package rego4k.benchmark.thresholds

import rego4k.benchmark.*
import rego4k.values.*
import java.io.File
import java.util.Locale
import kotlin.system.exitProcess

/**
 * Compares the results of the last benchmark run with the thresholds in `thresholds.txt`. It fails if rego4k is
 * much slower than native OPA, or if rego4k gives a wrong result for a case that native OPA gets right.
 *
 * It reads `native.json` and `jvm-hotspot.json`, the results of native OPA and of rego4k on HotSpot.
 * `benchGate`, `benchNightly` and `bench -Photspot` write these files.
 *
 * The check uses the ratio of the two engines, not the time of rego4k. Both engines run interleaved on the same
 * machine, so a slower machine changes both times, but not their ratio.
 * The ratio of a group is the geometric mean, over the cases of the group, of median(rego4k) / median(native).
 *
 * Usage: ThresholdCheck <suite> <benchDir> <tools>
 */
fun main(argv: Array<String>) {
    val args = BenchArgs(argv)
    // The file is next to the build file of the module. Gradle runs the check in the directory of the module.
    val thresholds = Threshold.read(File("thresholds.txt"))
    val native = readTimes(File(args.benchDir, "native.json"), "native")
    val rego4k = readTimes(File(args.benchDir, "jvm-hotspot.json"), "rego4k")
    val errors = mutableListOf<String>()

    for (case in native.values.filter { it.samples != null }) {
        if (rego4k[case.id]?.samples == null) errors += "rego4k: ${rego4k[case.id]?.status ?: "not run"}: ${case.id} (${case.note})"
    }
    for (category in native.values.map { it.category }.distinct().sorted()) {
        val groups = thresholds.filter { it.prefixes.isNotEmpty() && it.holds(category) }.map { it.group }
        if (groups.size != 1) errors += "category $category is in ${groups.size} groups $groups. Put it in one group in thresholds.txt."
    }

    println(String.format(Locale.ROOT, "%-12s %6s %8s %8s", "group", "cases", "ratio", "maximum"))
    for (threshold in thresholds) {
        val ratios = native.values.filter { threshold.holds(it.category) }.mapNotNull { n ->
            val r = rego4k[n.id]?.samples ?: return@mapNotNull null
            median(r) / median(n.samples ?: return@mapNotNull null)
        }
        val ratio = if (ratios.isEmpty()) Double.NaN else geomean(ratios.toDoubleArray())
        val over = ratios.isEmpty() || ratio > threshold.maxRatio
        println(String.format(Locale.ROOT, "%-12s %6d %8.3f %8.3f%s", threshold.group, ratios.size, ratio, threshold.maxRatio, if (over) "  FAIL" else ""))
        if (over) errors += "group ${threshold.group}: rego4k takes ${"%.3f".format(Locale.ROOT, ratio)} of the time of native OPA. The maximum is ${threshold.maxRatio}."
    }
    if (errors.isNotEmpty()) {
        System.err.println(errors.joinToString("\n"))
        exitProcess(1)
    }
}

/** The result of one engine for one case. [samples] is null if the engine did not get the correct result. */
private class Times(val id: String, val note: String, val category: String, val status: String, val samples: DoubleArray?)

/** Reads the results of [engine] from [file], in the format of `writeResults`. */
private fun readTimes(file: File, engine: String): Map<String, Times> {
    check(file.exists()) { "$file does not exist. Run benchGate, benchNightly or bench -Photspot first." }
    val cases = ((parseJson(file.readText()) as Obj)["cases"] as Arr).items.map { it as Obj }
    return cases.associate { c ->
        val id = (c["id"] as Str).value
        val status = (c["status"] as Obj)[engine]?.let { (it as Str).value } ?: "not run"
        val samples = ((c["samples"] as Obj)[engine] as Arr?)?.items?.map { (it as Num).value.toDouble() }?.toDoubleArray()
        id to Times(id, (c["note"] as Str).value, (c["category"] as Str).value, status,
            samples?.takeIf { status == "ok" && it.isNotEmpty() })
    }
}
