package rego4k.stdlib.objects

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The object builtins: `object.*`, and the `json.*` builtins of [JsonPaths] and [JsonPatch]. [JsonSchema] has the builtins that compile a regex. */
internal object Objects {
    fun unionObjects(a: Obj, b: Obj): Obj {
        var out = a
        for ((k, bv) in b.entries) {
            val av = out[k]
            out = out.with(k, if (av is Obj && bv is Obj) unionObjects(av, bv) else bv)
        }
        return out
    }

    private fun isSubset(sup: Value, sub: Value): Boolean = when {
        sup is Obj && sub is Obj -> sub.entries.all { (k, v) ->
            val sv = sup[k] ?: return@all false
            if (sv is Obj && v is Obj) isSubset(sv, v)
            else if (sv is SetV && v is SetV) isSubset(sv, v)
            else if (sv is Arr && v is Arr) isSubset(sv, v)
            else sv == v
        }
        sup is SetV && sub is SetV -> sub.all { it in sup }
        sup is Arr && sub is Arr -> {
            // `sub` must be a contiguous slice of `sup`.
            if (sub.size == 0) true
            else (0..sup.size - sub.size).any { i -> (0 until sub.size).all { j -> sup[i + j] == sub[j] } }
        }
        sup is Arr && sub is SetV -> sub.all { it in sup.items }
        else -> false
    }

    val all = listOf(
        Builtin("object.get", Type.function(Type.objectOf(Type.ANY, Type.ANY), Type.ANY, Type.ANY, result = Type.ANY)) { args ->
            val o = args.obj(0)
            val key = args[1]
            if (key is Arr) {
                var cur: Value? = o
                for (k in key.items) cur = cur?.index(k)
                cur ?: args[2]
            } else o[key] ?: args[2]
        },
        Builtin("object.keys", Type.function(Type.objectOf(Type.ANY, Type.ANY), result = Type.setOf(Type.ANY))) { args -> SetV(args.obj(0).keys) },
        Builtin("object.remove", Type.function(Type.objectOf(Type.ANY, Type.ANY), Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key !in keys }.map { it.key to it.value })
        },
        Builtin("object.filter", Type.function(Type.objectOf(Type.ANY, Type.ANY), Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key in keys }.map { it.key to it.value })
        },
        Builtin("object.union", Type.function(Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY), result = Type.objectOf(Type.ANY, Type.ANY))) { args -> unionObjects(args.obj(0), args.obj(1)) },
        Builtin("object.union_n", Type.function(Type.arrayOf(Type.objectOf(Type.ANY, Type.ANY)), result = Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val list = args.arr(0).items.map { it as? Obj ?: throw OperandTypeException("operand 1 must be array of objects but got array containing ${it.typeName}") }
            list.fold(Obj.EMPTY) { acc, o -> unionObjects(acc, o) }
        },
        Builtin("object.subset", Type.function(Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = Type.BOOLEAN)) { args ->
            val sup = args[0]; val sub = args[1]
            if (sup !is Obj && sup !is SetV && sup !is Arr) throw typeError(1, sup, "object", "set", "array")
            if (sub !is Obj && sub !is SetV && sub !is Arr) throw typeError(2, sub, "object", "set", "array")
            if (sup is Obj && sub !is Obj) throw OperandTypeException("operand 2 must be object when operand 1 is object")
            Bool(isSubset(sup, sub))
        },
    ) + JsonPaths.all + JsonPatch.all
}
