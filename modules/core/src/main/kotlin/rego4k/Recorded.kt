package rego4k

import rego4k.compiler.compiled.CompiledPolicy
import rego4k.evaluator.QueryResult
import rego4k.sources.MountedSource
import rego4k.sources.Source
import rego4k.sources.lazies.LazyDocument
import rego4k.sources.lazies.complete
import rego4k.sources.reads.ReadRecord
import rego4k.values.Value

/** The [result] of a query with lazy documents, and the [reads] of the documents that it depends on. See `Prepared.recorded`. */
class Recorded(val result: QueryResult, val reads: ReadRecord)

/** Evaluates with lazy documents: the [input], and the base [data] with a source at each path of [mounts]. */
internal fun recorded(policy: CompiledPolicy, input: Source?, data: Value, mounts: Map<List<String>, Source>, evaluate: (Value?, Value) -> QueryResult): Recorded {
    for (path in mounts.keys) checkNoRules(policy, path)
    val reads = ReadRecord()
    val documents = listOfNotNull(input?.let { LazyDocument(it, "input", reads) }, LazyDocument(MountedSource(data, mounts), "data", reads))
    // The caller reads the output after the evaluation, so the query reads it in full now. Then the record has all the reads.
    val result = evaluate(if (input == null) null else documents.first().value, documents.last().value!!).complete()
    documents.firstNotNullOfOrNull { it.failure }?.let { throw it }
    return Recorded(result, reads)
}

/** Checks that no rule is at [path], above it or below it. The evaluator merges a rule with the data, and reads all the keys of the data. */
private fun checkNoRules(policy: CompiledPolicy, path: List<String>) {
    val name = "data." + path.joinToString(".")
    require(policy.root.find(path) == null && path.indices.none { policy.root.find(path.take(it))?.rules?.isNotEmpty() == true }) {
        "the policy has a package or a rule at $name, so a source cannot be there"
    }
}

/** This result with no lazy parts. */
private fun QueryResult.complete() = QueryResult(
    solutions.map { row -> row.mapValues { it.value.complete() } }, expressions.map { row -> row.map { it.complete() } }, provided, calledImpureBuiltin,
)
