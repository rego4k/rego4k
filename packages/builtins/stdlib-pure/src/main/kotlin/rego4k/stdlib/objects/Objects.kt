package rego4k.stdlib.objects

import rego4k.types.ScalarType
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
        Builtin.Pure("object.get", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "key" to Type.ANY, "default" to Type.ANY, result = "value" to Type.ANY)) { args ->
            val o = args.obj(0)
            val key = args[1]
            if (key is Arr) {
                var cur: Value? = o
                for (k in key.items) cur = cur?.index(k)
                cur ?: args[2]
            } else o[key] ?: args[2]
        },
        Builtin.Pure("object.keys", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), result = "value" to Type.setOf(Type.ANY))) { args -> SetV(args.obj(0).keys) },
        Builtin.Pure("object.remove", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "keys" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "output" to Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key !in keys }.map { it.key to it.value })
        },
        Builtin.Pure("object.filter", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "keys" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "filtered" to Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key in keys }.map { it.key to it.value })
        },
        Builtin.Pure("object.union", Type.function("a" to Type.objectOf(Type.ANY, Type.ANY), "b" to Type.objectOf(Type.ANY, Type.ANY), result = "output" to Type.objectOf(Type.ANY, Type.ANY))) { args -> unionObjects(args.obj(0), args.obj(1)) },
        Builtin.Pure("object.union_n", Type.function("objects" to Type.arrayOf(Type.objectOf(Type.ANY, Type.ANY)), result = "output" to Type.objectOf(Type.ANY, Type.ANY))) { args ->
            val list = args.arr(0).items.map { it as? Obj ?: throw elementError(1, args[0], it, "object") }
            list.fold(Obj.EMPTY) { acc, o -> unionObjects(acc, o) }
        },
        Builtin.Pure("object.subset", Type.function("super" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), "sub" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "result" to ScalarType.BOOLEAN)) { args ->
            val sup = args[0]; val sub = args[1]
            val sameKind = (sup is Obj && sub is Obj) || (sup is SetV && sub is SetV) || (sup is Arr && (sub is Arr || sub is SetV))
            if (!sameKind) throw OperandTypeException("both arguments object.subset must be of the same type or array and set")
            Bool(isSubset(sup, sub))
        },
    ) + JsonPaths.all + JsonPatch.all
}
