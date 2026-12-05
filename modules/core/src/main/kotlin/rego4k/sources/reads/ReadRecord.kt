package rego4k.sources.reads

import rego4k.values.Str
import rego4k.values.Value

/**
 * Keeps the reads of one evaluation, in their order. The application decides what to do with them: keep them, log them
 * or sign them. The record keeps a reference to each value that the evaluation read, so a query that reads the whole
 * input keeps the whole input in memory.
 */
class ReadRecord : ReadRecorder {
    private val all = ArrayList<Read>()

    /** The reads, in the order of the evaluation. */
    val reads: List<Read> get() = all

    override fun record(read: Read) {
        all += read
    }

    /**
     * The reads without the reads that other reads show already. The keys of an object show its size and its type. A
     * value below a string key shows that the node is an object. An absent child does not show it: the node can also be
     * `false`.
     */
    fun compact(): List<Read> {
        val keys = all.filter { it.aspect == Aspect.KEYS }.map(::place).toSet()
        val parents = all.filter { it.aspect != Aspect.ABSENT && it.path.lastOrNull() is Str }.map { it.root to it.path.dropLast(1) }.toSet()
        return all.filterNot { read ->
            val place = place(read)
            !read.recovered && when (read.aspect) {
                Aspect.TYPE -> place in keys || place in parents
                Aspect.SIZE -> place in keys
                else -> false
            }
        }
    }

    private fun place(read: Read): Pair<String, List<Value>> = read.root to read.path
}
