package rego4k.stdlib.arrays

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The array builtins: `array.concat`, `array.slice`, `array.reverse` and `array.flatten`. */
internal object Arrays {
    val all = listOf(
        Builtin.Pure("array.concat", Type.function("x" to Type.arrayOf(Type.ANY), "y" to Type.arrayOf(Type.ANY), result = "z" to Type.arrayOf(Type.ANY)), description = "Concatenates two arrays.") { args -> Arr(args.arr(0).items + args.arr(1).items) },
        Builtin.Pure("array.slice", Type.function("arr" to Type.arrayOf(Type.ANY), "start" to ScalarType.NUMBER, "stop" to ScalarType.NUMBER, result = "slice" to Type.arrayOf(Type.ANY)), description = "Returns a slice of a given array. If `start` is greater or equal than `stop`, `slice` is `[]`.") { args ->
            val a = args.arr(0)
            val start = args.int(1)
            // As OPA does, a start after the end gives an empty array before the stop is read.
            if (start >= a.size) return@Pure Arr.EMPTY
            val stop = args.int(2).coerceIn(0, a.size.toLong())
            if (start >= stop) Arr.EMPTY else Arr(a.items.subList(start.coerceAtLeast(0).toInt(), stop.toInt()))
        },
        Builtin.Pure("array.reverse", Type.function("arr" to Type.arrayOf(Type.ANY), result = "rev" to Type.arrayOf(Type.ANY)), description = "Returns the reverse of a given array.") { args -> Arr(args.arr(0).items.reversed()) },
        Builtin.Pure("array.flatten", Type.function("arr" to Type.arrayOf(Type.ANY), result = "flattened" to Type.arrayOf(Type.ANY)), description = "Non-recursively unpacks array items in arr into the flattened array. Other types are appended as-is.") { args ->
            Arr(args.arr(0).items.flatMap { if (it is Arr) it.items else listOf(it) })
        },
    )
}
