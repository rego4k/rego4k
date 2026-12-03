package rego4k.ast.traversals

// A deep term, for example 10000 nested comprehensions, makes a deep recursion of the functions that walk it. The stack
// of a JVM thread has a fixed size. Thus a walk of the terms uses one of these forms:
// - A walk that only visits the nodes uses a loop with a stack ([walk]).
// - A recursion of one function that computes a result from the results of the parts uses a `DeepRecursiveFunction`.
// - A recursion of more than one function, for example through the bodies of comprehensions, uses suspend functions
//   that a `Trampoline` runs. One function of each cycle of the recursion calls `checkpoint`.

/**
 * Visits [first] and the nodes in it, in the order of the source. [visit] gets each node, and returns the nodes in it
 * that the walk visits after it. A node comes before its parts, as in a recursion.
 */
internal inline fun <N> walk(first: N, visit: (N) -> List<N>) {
    // The nodes that the walk must visit. The next node is at the end.
    val pending = ArrayDeque<N>()
    pending.addLast(first)
    while (pending.isNotEmpty()) {
        val parts = visit(pending.removeLast())
        for (i in parts.lastIndex downTo 0) pending.addLast(parts[i])
    }
}
