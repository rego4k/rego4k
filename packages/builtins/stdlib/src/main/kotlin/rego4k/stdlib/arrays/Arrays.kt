package rego4k.stdlib.arrays

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The array builtins: `array.concat`, `array.slice`, `array.reverse` and `array.flatten`. */
internal object Arrays {
    val all = listOf(
        Builtin("array.concat", Type.function(Type.arrayOf(Type.ANY), Type.arrayOf(Type.ANY), result = Type.arrayOf(Type.ANY))) { args -> Arr(args.arr(0).items + args.arr(1).items) },
        Builtin("array.slice", Type.function(Type.arrayOf(Type.ANY), ScalarType.NUMBER, ScalarType.NUMBER, result = Type.arrayOf(Type.ANY))) { args ->
            val a = args.arr(0)
            val start = args.int(1)
            // As OPA does, a start after the end gives an empty array before the stop is read.
            if (start >= a.size) return@Builtin Arr.EMPTY
            val stop = args.int(2).coerceIn(0, a.size.toLong())
            if (start >= stop) Arr.EMPTY else Arr(a.items.subList(start.coerceAtLeast(0).toInt(), stop.toInt()))
        },
        Builtin("array.reverse", Type.function(Type.arrayOf(Type.ANY), result = Type.arrayOf(Type.ANY))) { args -> Arr(args.arr(0).items.reversed()) },
        Builtin("array.flatten", Type.function(Type.arrayOf(Type.ANY), result = Type.arrayOf(Type.ANY))) { args ->
            Arr(args.arr(0).items.flatMap { if (it is Arr) it.items else listOf(it) })
        },
    )
}
