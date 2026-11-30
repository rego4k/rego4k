package rego4k.stdlib.sets

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The set builtins: `&`, `|`, `intersection` and `union`. The `numbers` package has `minus`, which is also the set difference. */
internal object Sets {
    private fun setOp(name: String, f: (SetV, SetV) -> SetV) = Builtin(name, Type.function(Type.setOf(Type.ANY), Type.setOf(Type.ANY), result = Type.setOf(Type.ANY))) { args -> f(args.set(0), args.set(1)) }

    val all = listOf(
        setOp("and") { a, c -> SetV(a.filter { it in c }) },
        setOp("or") { a, c -> SetV(a + c) },
        Builtin("intersection", Type.function(Type.setOf(Type.setOf(Type.ANY)), result = Type.setOf(Type.ANY))) { args ->
            val sets = args.set(0).map { it as? SetV ?: throw OperandTypeException("operand 1 must be set of sets but got set containing ${it.typeName}") }
            if (sets.isEmpty()) SetV.EMPTY else SetV(sets.first().filter { x -> sets.all { x in it } })
        },
        Builtin("union", Type.function(Type.setOf(Type.setOf(Type.ANY)), result = Type.setOf(Type.ANY))) { args ->
            val sets = args.set(0).map { it as? SetV ?: throw OperandTypeException("operand 1 must be set of sets but got set containing ${it.typeName}") }
            SetV(sets.flatten())
        },
    )
}
