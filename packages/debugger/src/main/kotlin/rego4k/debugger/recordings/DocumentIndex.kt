package rego4k.debugger.recordings

import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Value
import rego4k.values.index
import java.util.IdentityHashMap

/**
 * The path of each part of the [input] and the [data] of a query, by the identity of the part. It finds the part of
 * the documents that a read examines (see [examined]).
 *
 * The parts are the arrays and the objects that are not empty. An empty array or object can be one shared object, so
 * its identity does not tell where it is. A JSON parse makes a new object for each other array and object.
 *
 * ```rego
 * some u in input.users     # u is the object at input.users[1]
 * u.name == "bob"           # Read u.name: the path is input.users[1].name
 * ```
 */
class DocumentIndex(private val input: Value?, private val data: Value) {
    private val paths = IdentityHashMap<Value, DocumentPath>()

    init {
        input?.let { add(DocumentPath("input", emptyList()), it) }
        add(DocumentPath("data", emptyList()), data)
    }

    /**
     * The [LastRead] of [read]: the part of the input or the data that it examines.
     * - A read of `input` or `data` examines the value at its path, if the value there is the value of the read.
     *   A `with` modifier can replace the document. Then the read examines a value that the policy made.
     * - A read of a local var examines the part of the documents that is the value of the var (see
     *   [TraceEvent.Read.base]). If the value of the var is not a part of the documents, the policy made it.
     * - A part of a value that the policy made can be a part of the documents. Then the read shows the first such part
     *   on its path.
     *
     * ```rego
     * m := object.union(input.user, {"admin": false})
     * m.roles[0]      # the policy made m, but m.roles is the array input.user.roles: the read shows input.user.roles[0]
     * m.name          # the policy made m, and "alice" has no identity in the input: the read shows no part
     * ```
     */
    fun examined(read: TraceEvent.Read): LastRead {
        val document = when (read.root) {
            "input" -> input
            "data" -> data
            else -> null
        }
        if (read.base == null && document != null && valueAt(document, read.path) == read.value) {
            return LastRead(read.root, read.path, DocumentPath(read.root, read.path), made = false)
        }
        // The policy made the value of the root. Find the first part on the path that is a part of the documents.
        var part: Value? = read.base
        for (i in 0..read.path.size) {
            if (i == read.path.size) part = read.value else if (i > 0) part = part?.index(read.path[i - 1])
            val at = part?.let { paths[it] } ?: continue
            val examined = at.copy(path = at.path + read.path.subList(i, read.path.size))
            return LastRead(read.root, read.path, examined, made = read.base == null || i > 0)
        }
        return LastRead(read.root, read.path, null, made = true)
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

/** The value at [path] in [document], or null if the path is not in it. */
private fun valueAt(document: Value, path: List<Value>): Value? = path.fold(document as Value?) { v, key -> v?.index(key) }
