package rego4k.stdlib.types

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The type builtins: `is_number`, `is_string` and the other `is_` builtins, and `type_name`. */
internal object Types {
    private fun isType(name: String, f: (Value) -> Boolean) = Builtin.Pure(name, Type.function("x" to Type.ANY, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(f(args[0])) }

    val all = listOf(
        isType("is_number") { it is Num },
        isType("is_string") { it is Str },
        isType("is_boolean") { it is Bool },
        isType("is_array") { it is Arr },
        isType("is_set") { it is SetV },
        isType("is_object") { it is Obj },
        isType("is_null") { it is Null },
        Builtin.Pure("type_name", Type.function("x" to Type.ANY, result = "type" to ScalarType.STRING)) { args -> Str(args[0].typeName) },
    )
}
