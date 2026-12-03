package rego4k.evaluator.contexts

import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The variable bindings of one body, with an undo trail.
 *
 * The evaluator does not copy the bindings for each branch of a search. It binds a var, calls the continuation,
 * and then undoes the binding. The trail records the order of the bindings, so [undo] removes the newest first.
 *
 * ```rego
 * some x in [1, 2]
 * x > 1
 * # mark = env.mark()      the trail is []
 * # env.bind("x", 1)       the trail is [x]. The continuation `x > 1` fails.
 * # env.undo(mark)         the trail is [] again
 * # env.bind("x", 2)       the continuation `x > 1` succeeds and gives the solution x = 2
 * # env.undo(mark)
 * ```
 *
 * The query, each rule branch and each function branch start with a new [Env].
 * A comprehension, `every` and a nested body use the [Env] of the body around them.
 * The compiler gives their locals unique names (`x$1`), so these locals do not collide with the outer vars.
 */
@Rego4kVolatile class Env {
    private val bindings = HashMap<String, Value>()
    private val trail = ArrayList<String>()

    /** The value of the var [name], or null if the var is not bound. */
    operator fun get(name: String): Value? = bindings[name]

    fun isBound(name: String) = bindings.containsKey(name)

    /** The current length of the trail. Give it to [undo] to remove the bindings that come after it. */
    fun mark() = trail.size

    fun bind(name: String, v: Value) {
        bindings[name] = v
        trail.add(name)
    }

    /** The vars that were bound after [mark], with their values, in the order of their bindings. A tracer shows them. */
    fun bindings(mark: Int = 0): Map<String, Value> = trail.subList(mark, trail.size).associateWith { bindings.getValue(it) }

    /** Removes the bindings that were made after [mark], the newest first. */
    fun undo(mark: Int) {
        while (trail.size > mark) bindings.remove(trail.removeAt(trail.size - 1))
    }
}
