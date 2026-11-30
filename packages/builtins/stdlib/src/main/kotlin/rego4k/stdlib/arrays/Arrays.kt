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
            var start = args.int(1)
            var stop = args.int(2)
            if (start < 0) start = 0
            if (stop > a.size) stop = a.size
            if (start >= stop) Arr.EMPTY else Arr(a.items.subList(start, stop))
        },
        Builtin("array.reverse", Type.function(Type.arrayOf(Type.ANY), result = Type.arrayOf(Type.ANY))) { args -> Arr(args.arr(0).items.reversed()) },
        Builtin("array.flatten", Type.function(Type.arrayOf(Type.ANY), result = Type.arrayOf(Type.ANY))) { args ->
            Arr(args.arr(0).items.flatMap { if (it is Arr) it.items else listOf(it) })
        },
    )
}
