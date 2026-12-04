package rego4k.stdlib.sets

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The set builtins: `&`, `|`, `intersection` and `union`. The `numbers` package has `minus`, which is also the set difference. */
object Sets {
    private fun setOp(name: String, description: String, f: (SetV, SetV) -> SetV) =
        Builtin.Pure(name, Type.function("x" to Type.setOf(Type.ANY), "y" to Type.setOf(Type.ANY), result = "z" to Type.setOf(Type.ANY)), description = description) { args -> f(args.set(0), args.set(1)) }

    /**
     * The intersection of [a] and [b], with the items of the smaller set, or of [a] if the sizes are equal, as in OPA
     * (`set.Intersect`). The choice shows for two equal numbers with different text, for example `1` and `1.0`.
     */
    @Rego4kVolatile fun intersect(a: SetV, b: SetV): SetV = if (b.size < a.size) SetV(b.filter { it in a }) else SetV(a.filter { it in b })

    val all = listOf(
        setOp("and", "Returns the intersection of two sets.") { a, c -> intersect(a, c) },
        setOp("or", "Returns the union of two sets.") { a, c -> SetV(a + c) },
        Builtin.Pure("intersection", Type.function("xs" to Type.setOf(Type.setOf(Type.ANY)), result = "y" to Type.setOf(Type.ANY)), description = "Returns the intersection of the given input sets.") { args ->
            val sets = args.set(0).map { it as? SetV ?: throw typeError(1, it, "set") }
            if (sets.isEmpty()) SetV.EMPTY else sets.reduce(::intersect)
        },
        Builtin.Pure("union", Type.function("xs" to Type.setOf(Type.setOf(Type.ANY)), result = "y" to Type.setOf(Type.ANY)), description = "Returns the union of the given input sets.") { args ->
            val sets = args.set(0).map { it as? SetV ?: throw typeError(1, it, "set") }
            SetV(sets.flatten())
        },
    )
}
