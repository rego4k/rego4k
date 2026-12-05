package rego4k.soak.batches

/**
 * The classes of a [target] that one run of PIT mutates. [classes] are the names of the outer classes, and [bytes] is the
 * size of their bytecode, with their inner classes. A batch has one or more whole [packages], or one part of a large
 * package, for example `rego4k.evaluator#2of6`.
 */
data class Batch(val target: Target, val packages: List<String>, val classes: List<String>, val bytes: Long) {
    /** The name of the batch: its module and its first package, and the number of the other packages, for example `core/rego4k.ast+3`. */
    val id = "${target.name}/${packages.first()}" + if (packages.size > 1) "+${packages.size - 1}" else ""

    /** The patterns of PIT for the classes of the batch: each outer class, and its inner classes. */
    val patterns get() = classes.flatMap { listOf(it, "$it\$*") }

    /** The package of the batch that holds the class [className], with its part, for example `rego4k.evaluator#2of6`. */
    fun packageOf(className: String) = className.substringBeforeLast('.', "").let { pkg -> packages.first { it.substringBefore('#') == pkg } }

    operator fun plus(other: Batch) = Batch(target, packages + other.packages, classes + other.classes, bytes + other.bytes)
}

/** The directory of the batch [id] in the state directory, for example `mutation/core_rego4k.values`. */
fun directory(id: String) = "mutation/" + id.replace(Regex("[^A-Za-z0-9.-]"), "_")

/**
 * The batches of the packages of the [targets], the smallest first. Thus a run that ends early has the summaries of the
 * most packages. The batches come from the class files of the build, so a new package needs no change here.
 * - A package with more than [MAX_BYTES] of bytecode gets parts, in the order of the names of its classes.
 * - Packages and parts that follow each other in the order of their names make one batch, up to [MAX_BYTES]. Each run
 *   of PIT first runs all the tests for their coverage: for core and stdlib-pure, this took 6 min on a loaded machine.
 *   Thus a batch for each small package costs too much.
 * - With a [focus], only the classes that its targets examine.
 */
fun batches(targets: List<Target>, focus: Focus? = null): List<Batch> = targets.flatMap { target ->
    val sizes = sortedMapOf<String, Long>()
    for (dir in target.classes.filter { it.isDirectory }) {
        dir.walk().filter { it.isFile && it.extension == "class" }.forEach { file ->
            val outer = file.relativeTo(dir).invariantSeparatorsPath.removeSuffix(".class").replace('/', '.').substringBefore('$')
            if (focus?.examines(outer) ?: true) sizes[outer] = (sizes[outer] ?: 0) + file.length()
        }
    }
    val parts = sizes.entries.groupBy { it.key.substringBeforeLast('.', "") }.flatMap { (pkg, classes) ->
        val parts = mutableListOf(mutableListOf<Map.Entry<String, Long>>())
        for (c in classes) {
            if (parts.last().isNotEmpty() && parts.last().sumOf { it.value } + c.value > MAX_BYTES) parts += mutableListOf<Map.Entry<String, Long>>()
            parts.last() += c
        }
        parts.mapIndexed { i, part ->
            Batch(target, listOf(pkg + if (parts.size > 1) "#${i + 1}of${parts.size}" else ""), part.map { it.key }, part.sumOf { it.value })
        }
    }
    parts.fold(listOf<Batch>()) { batches, part ->
        val last = batches.lastOrNull()
        if (last != null && last.bytes + part.bytes <= MAX_BYTES) batches.dropLast(1) + (last + part) else batches + part
    }
}.sortedWith(compareBy({ it.bytes }, { it.id }))

/** A selection of the [targets] of the fuzzer, and the packages that they examine ([code]). PIT mutates only these packages. */
class Focus(val targets: Regex, val code: List<String>) {
    fun examines(className: String) = code.any { className.startsWith("$it.") }
}

/**
 * The largest size of the bytecode of a batch. The package `rego4k.values` has 69 KB of bytecode, and PIT took 2 h 27 min
 * for it with 2 threads. Thus a stop loses at most a few hours of PIT.
 */
const val MAX_BYTES = 64L * 1024
