package rego4k.stdlib.arrays

import rego4k.builtins.*
import rego4k.values.*

/** The array builtins: `array.concat`, `array.slice`, `array.reverse` and `array.flatten`. */
internal object Arrays {
    val all = listOf(
        Builtin("array.concat", 2) { args -> Arr(args.arr(0).items + args.arr(1).items) },
        Builtin("array.slice", 3) { args ->
            val a = args.arr(0)
            var start = args.int(1)
            var stop = args.int(2)
            if (start < 0) start = 0
            if (stop > a.size) stop = a.size
            if (start >= stop) Arr.EMPTY else Arr(a.items.subList(start, stop))
        },
        Builtin("array.reverse", 1) { args -> Arr(args.arr(0).items.reversed()) },
        Builtin("array.flatten", 1) { args ->
            Arr(args.arr(0).items.flatMap { if (it is Arr) it.items else listOf(it) })
        },
    )
}
