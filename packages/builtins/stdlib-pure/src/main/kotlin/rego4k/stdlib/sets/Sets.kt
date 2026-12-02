package rego4k.stdlib.sets

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The set builtins: `&`, `|`, `intersection` and `union`. The `numbers` package has `minus`, which is also the set difference. */
internal object Sets {
    private fun setOp(name: String, description: String, f: (SetV, SetV) -> SetV) =
        Builtin.Pure(name, Type.function("x" to Type.setOf(Type.ANY), "y" to Type.setOf(Type.ANY), result = "z" to Type.setOf(Type.ANY)), description = description) { args -> f(args.set(0), args.set(1)) }

    val all = listOf(
        setOp("and", "Returns the intersection of two sets.") { a, c -> SetV(a.filter { it in c }) },
        setOp("or", "Returns the union of two sets.") { a, c -> SetV(a + c) },
        Builtin.Pure("intersection", Type.function("xs" to Type.setOf(Type.setOf(Type.ANY)), result = "y" to Type.setOf(Type.ANY)), description = "Returns the intersection of the given input sets.") { args ->
            val sets = args.set(0).map { it as? SetV ?: throw typeError(1, it, "set") }
            if (sets.isEmpty()) SetV.EMPTY else SetV(sets.first().filter { x -> sets.all { x in it } })
        },
        Builtin.Pure("union", Type.function("xs" to Type.setOf(Type.setOf(Type.ANY)), result = "y" to Type.setOf(Type.ANY)), description = "Returns the union of the given input sets.") { args ->
            val sets = args.set(0).map { it as? SetV ?: throw typeError(1, it, "set") }
            SetV(sets.flatten())
        },
    )
}
