package rego4k.sources.reads

import rego4k.sources.Node
import rego4k.sources.Source
import rego4k.values.Num
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

/**
 * Decides if a decision still holds after its documents changed, from the reads of its evaluation. It has two phases,
 * as a signals library such as alien-signals has:
 * 1. [affected] reads nothing. It finds the reads that a change of the paths can affect.
 * 2. [dirty] reads each path of the reads again, and compares the values. A value that changed and changed back
 *    leaves the decision clean.
 *
 * The reads are not all the facts of a decision. Evaluate it again if the policy or a plain document changed, if the
 * query read a provided value such as the time, or if it called an impure builtin.
 */
interface DirtyCheck {
    /** True if a change at one of the [changed] paths of a root can change one of the [reads]. */
    fun affected(reads: List<Read>, changed: List<Pair<String, List<Value>>>): Boolean

    /**
     * True if a read of [reads] gives another value from the source of its root in [sources] now. Each value goes
     * through [digest] first, so a caller can keep a record with digests (see [digests]).
     */
    fun dirty(reads: List<Read>, sources: Map<String, Source>, digest: (Value) -> Value = { it }): Boolean

    companion object {
        @JvmStatic
        @JvmName("create")
        operator fun invoke(): DirtyCheck = ReadsDirtyCheck
    }
}

/** The [DirtyCheck] of rego4k. */
object ReadsDirtyCheck : DirtyCheck {
    override fun affected(reads: List<Read>, changed: List<Pair<String, List<Value>>>): Boolean = reads.any { read ->
        changed.any { (root, path) -> root == read.root && affects(path, read) }
    }

    /**
     * True if a change at [path] can change the [read]: a change at its path or above it, or a change below it that the
     * aspect of the read sees. A change of a child adds or removes a key only at the level below the read.
     */
    private fun affects(path: List<Value>, read: Read): Boolean = when {
        startsWith(read.path, path) -> true
        !startsWith(path, read.path) -> false
        else -> when (read.aspect) {
            Aspect.VALUE, Aspect.ABSENT -> true
            Aspect.KEYS, Aspect.SIZE -> path.size == read.path.size + 1
            Aspect.TYPE -> false
        }
    }

    override fun dirty(reads: List<Read>, sources: Map<String, Source>, digest: (Value) -> Value): Boolean = reads.any { read ->
        val source = sources[read.root] ?: throw IllegalArgumentException("no source of ${read.root}")
        val now = aspect(source.node(read.path), read.aspect)
        now?.let(digest) != read.value
    }

    /** The value of the [aspect] of [node], as a read gives it. */
    private fun aspect(node: Node, aspect: Aspect): Value? = when (node) {
        is Node.Recovered -> aspect(node.node, aspect)
        Node.Absent -> if (aspect == Aspect.ABSENT) null else Str("absent")
        is Node.Complete -> if (aspect == Aspect.VALUE) node.value else Str(node.value.typeName)
        is Node.Object -> when (aspect) {
            Aspect.TYPE -> Str("object")
            Aspect.KEYS -> SetV(node.keys())
            Aspect.SIZE -> Num(node.keys().size)
            else -> Str("object")
        }
        is Node.Array -> when (aspect) {
            Aspect.TYPE -> Str("array")
            Aspect.SIZE -> Num(node.size())
            else -> Str("array")
        }
    }

    private fun startsWith(path: List<Value>, start: List<Value>) = path.size >= start.size && path.subList(0, start.size) == start
}

/** These reads with [digest] of each value, for example a SHA-256. A record with digests keeps less memory. */
fun List<Read>.digests(digest: (Value) -> Value): List<Read> = map { read -> read.copy(value = read.value?.let(digest)) }
