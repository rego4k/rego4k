package rego4k.debugger.recordings

import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Value
import java.util.IdentityHashMap

/**
 * The path of each part of the [input] and the [data] of a query, by the identity of the part. It finds the path in the
 * documents of a read of a local var (see [TraceEvent.Read.base]).
 *
 * The parts are the arrays and the objects that are not empty. An empty array or object can be one shared object, so
 * its identity does not tell where it is. A JSON parse makes a new object for each other array and object.
 *
 * ```rego
 * some u in input.users     # u is the object at input.users[1]
 * u.name == "bob"           # Read u.name: the path is input.users[1].name
 * ```
 */
class DocumentIndex(input: Value?, data: Value) {
    private val paths = IdentityHashMap<Value, DocumentPath>()

    init {
        input?.let { add(DocumentPath("input", emptyList()), it) }
        add(DocumentPath("data", emptyList()), data)
    }

    /** The path of the [read] in the input or the data, or null if the value that it reads is not a part of them. */
    fun pathOf(read: TraceEvent.Read): DocumentPath? = when {
        read.base == null -> DocumentPath(read.root, read.path)
        else -> paths[read.base]?.let { it.copy(path = it.path + read.path) }
    }

    /** Adds the parts of [document] at [at]. A loop with a stack walks the parts, so a deep document does not overflow the stack. */
    private fun add(at: DocumentPath, document: Value) {
        val pending = ArrayDeque(listOf(at to document))
        while (pending.isNotEmpty()) {
            val (path, part) = pending.removeLast()
            val children = when (part) {
                is Arr -> part.items.mapIndexed { i, item -> Num(i) to item }
                is Obj -> part.entries.map { (key, value) -> key to value }
                else -> emptyList()
            }
            if (children.isEmpty()) continue
            paths.putIfAbsent(part, path)
            children.forEach { (key, child) -> pending.addLast(path.copy(path = path.path + key) to child) }
        }
    }
}
