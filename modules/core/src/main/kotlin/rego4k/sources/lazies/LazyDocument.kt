package rego4k.sources.lazies

import rego4k.errors.RegoException
import rego4k.sources.Node
import rego4k.sources.Source
import rego4k.sources.reads.Aspect
import rego4k.sources.reads.Read
import rego4k.sources.reads.ReadRecorder
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

/**
 * A document of one evaluation that gets each value from [source] when the policy reads it. The [recorder] gets each
 * read, with the [root] (`input` or `data`) and the path below [prefix]. The [source] gets the path without [prefix].
 *
 * The document keeps each node that it read. Thus one evaluation sees one snapshot of the source. Use a new document for
 * each evaluation, and only in one thread at a time.
 */
class LazyDocument(
    private val source: Source,
    private val root: String,
    private val recorder: ReadRecorder = ReadRecorder.NONE,
    private val prefix: List<Value> = emptyList(),
) {
    /**
     * The first error of the source, or null. A builtin can catch the error of a read, for example `http.send` for its
     * body, so the caller of the evaluation must examine this too.
     */
    var failure: RegoException? = null
        private set

    /** The value of the document, or null if the source has no value at its root. */
    val value: Value? by lazy(LazyThreadSafetyMode.NONE) { read(emptyList()) }

    /** The value at [path], or null if there is none. It is lazy if it is an object or an array. */
    internal fun read(path: List<Value>): Value? = value(path, call(path) { source.node(path) }, recovered = false)

    private fun value(path: List<Value>, node: Node, recovered: Boolean): Value? = when (node) {
        Node.Absent -> null.also { record(path, Aspect.ABSENT, null, recovered) }
        is Node.Complete -> node.value.also { record(path, Aspect.VALUE, it, recovered) }
        is Node.Object -> LazyObj(this, path, node.keys).also { record(path, Aspect.TYPE, Str(it.typeName), recovered) }
        is Node.Array -> Arr.deferred(LazyItems(this, path, node.size)).also { record(path, Aspect.TYPE, Str(it.typeName), recovered) }
        is Node.Recovered -> value(path, node.node, recovered = true)
    }

    /** The keys of the object at [path]. */
    internal fun keys(path: List<Value>, keys: () -> Set<Value>): Set<Value> =
        call(path, keys).also { record(path, Aspect.KEYS, SetV(it), recovered = false) }

    /** The size of the object or the array at [path]. */
    internal fun size(path: List<Value>, size: () -> Int): Int =
        call(path, size).also { record(path, Aspect.SIZE, Num(it), recovered = false) }

    /** The value at [path], which the source must have, because it gave the key or the index. */
    internal fun missing(path: List<Value>): RegoException = fail(path, "the source gives the key, but no value")

    private fun record(path: List<Value>, aspect: Aspect, value: Value?, recovered: Boolean) =
        recorder.record(Read(root, prefix + path, aspect, value, recovered))

    private fun <T> call(path: List<Value>, get: () -> T): T {
        failure?.let { throw it }
        return try {
            get()
        } catch (e: Exception) {
            throw fail(path, e.message ?: e.javaClass.simpleName).apply { initCause(e) }
        }
    }

    private fun fail(path: List<Value>, message: String): RegoException {
        val ref = root + (prefix + path).joinToString("") { "[$it]" }
        return RegoException(RegoException.SOURCE, "$ref: $message").also { failure = it }
    }
}
