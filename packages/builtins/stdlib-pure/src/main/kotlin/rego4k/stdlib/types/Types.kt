package rego4k.stdlib.types

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The type builtins: `is_number`, `is_string` and the other `is_` builtins, and `type_name`. */
internal object Types {
    private fun isType(name: String, description: String, f: (Value) -> Boolean) =
        Builtin.Pure(name, Type.function("x" to Type.ANY, result = "result" to ScalarType.BOOLEAN), description = description) { args -> Bool(f(args[0])) }

    val all = listOf(
        isType("is_number", "Returns `true` if the input value is a number.") { it is Num },
        isType("is_string", "Returns `true` if the input value is a string.") { it is Str },
        isType("is_boolean", "Returns `true` if the input value is a boolean.") { it is Bool },
        isType("is_array", "Returns `true` if the input value is an array.") { it is Arr },
        isType("is_set", "Returns `true` if the input value is a set.") { it is SetV },
        isType("is_object", "Returns true if the input value is an object") { it is Obj },
        isType("is_null", "Returns `true` if the input value is null.") { it is Null },
        Builtin.Pure("type_name", Type.function("x" to Type.ANY, result = "type" to ScalarType.STRING), description = "Returns the type of its input value.") { args -> Str(args[0].typeName) },
    )
}
