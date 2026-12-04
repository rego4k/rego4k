package rego4k.stdlib.objects

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The object builtins: `object.*`, and the `json.*` builtins of [JsonPaths] and [JsonPatch]. [JsonSchema] has the builtins that compile a regex. */
object Objects {
    @Rego4kVolatile fun unionObjects(a: Obj, b: Obj): Obj {
        var out = a
        for ((k, bv) in b.entries) {
            val av = out[k]
            out = out.with(k, if (av is Obj && bv is Obj) unionObjects(av, bv) else bv)
        }
        return out
    }

    /**
     * The result of `object.subset`. Objects and sets compare recursively. An array [sub] must be a contiguous slice of an
     * array [sup]. For an array [sup] and a set [sub], OPA counts the items of [sup] that [sub] has.
     */
    @Rego4kVolatile fun isSubset(sup: Value, sub: Value): Boolean = when {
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
        // As in OPA (`arraySetSubset`), each item of `sup` that `sub` has counts, also a repeated item. The check stops
        // when the count is the size of `sub`. Thus an empty `sup` gives false, and `[1, 1]` has the set `{1, 2}`.
        sup is Arr && sub is SetV -> {
            var unmatched = sub.size
            sup.items.any { if (it in sub) unmatched--; unmatched == 0 }
        }
        else -> false
    }

    val all = listOf(
        Builtin.Pure("object.get", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "key" to Type.ANY, "default" to Type.ANY, result = "value" to Type.ANY), description = "Returns value of an object's key if present, otherwise a default. If the supplied `key` is an `array`, then `object.get` will search through a nested object or array using each key in turn. For example: `object.get({\"a\": [{ \"b\": true }]}, [\"a\", 0, \"b\"], false)` results in `true`.") { args ->
            val o = args.obj(0)
            val key = args[1]
            if (key is Arr) {
                var cur: Value? = o
                for (k in key.items) cur = cur?.index(k)
                cur ?: args[2]
            } else o[key] ?: args[2]
        },
        Builtin.Pure("object.keys", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), result = "value" to Type.setOf(Type.ANY)), description = "Returns a set of an object's keys. For example: `object.keys({\"a\": 1, \"b\": true, \"c\": \"d\")` results in `{\"a\", \"b\", \"c\"}`.") { args -> SetV(args.obj(0).keys) },
        Builtin.Pure("object.remove", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "keys" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "output" to Type.objectOf(Type.ANY, Type.ANY)), description = "Removes specified keys from an object.") { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key !in keys }.map { it.key to it.value })
        },
        Builtin.Pure("object.filter", Type.function("object" to Type.objectOf(Type.ANY, Type.ANY), "keys" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "filtered" to Type.objectOf(Type.ANY, Type.ANY)), description = "Filters the object by keeping only specified keys. For example: `object.filter({\"a\": {\"b\": \"x\", \"c\": \"y\"}, \"d\": \"z\"}, [\"a\"])` will result in `{\"a\": {\"b\": \"x\", \"c\": \"y\"}}`).") { args ->
            val o = args.obj(0)
            val keys: Collection<Value> = when (val k = args[1]) {
                is Arr -> k.items
                is SetV -> k.toSet()
                is Obj -> k.keys
                else -> throw typeError(2, k, "object", "set", "array")
            }
            Obj(o.entries.filter { it.key in keys }.map { it.key to it.value })
        },
        Builtin.Pure("object.union", Type.function("a" to Type.objectOf(Type.ANY, Type.ANY), "b" to Type.objectOf(Type.ANY, Type.ANY), result = "output" to Type.objectOf(Type.ANY, Type.ANY)), description = "Creates a new object of the asymmetric union of two objects. For example: `object.union({\"a\": 1, \"b\": 2, \"c\": {\"d\": 3}}, {\"a\": 7, \"c\": {\"d\": 4, \"e\": 5}})` will result in `{\"a\": 7, \"b\": 2, \"c\": {\"d\": 4, \"e\": 5}}`.") { args -> unionObjects(args.obj(0), args.obj(1)) },
        Builtin.Pure("object.union_n", Type.function("objects" to Type.arrayOf(Type.objectOf(Type.ANY, Type.ANY)), result = "output" to Type.objectOf(Type.ANY, Type.ANY)), description = "Creates a new object that is the asymmetric union of all objects merged from left to right. For example: `object.union_n([{\"a\": 1}, {\"b\": 2}, {\"a\": 3}])` will result in `{\"b\": 2, \"a\": 3}`.") { args ->
            val list = args.arr(0).items.map { it as? Obj ?: throw elementError(1, args[0], it, "object") }
            list.fold(Obj.EMPTY) { acc, o -> unionObjects(acc, o) }
        },
        Builtin.Pure("object.subset", Type.function("super" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), "sub" to Type.anyOf(Type.arrayOf(Type.ANY), Type.objectOf(Type.ANY, Type.ANY), Type.setOf(Type.ANY)), result = "result" to ScalarType.BOOLEAN), description = "Determines if an object `sub` is a subset of another object `super`.Object `sub` is a subset of object `super` if and only if every key in `sub` is also in `super`, **and** for all keys which `sub` and `super` share, they have the same value. This function works with objects, sets, arrays and a set of array and set.If both arguments are objects, then the operation is recursive, e.g. `{\"c\": {\"x\": {10, 15, 20}}` is a subset of `{\"a\": \"b\", \"c\": {\"x\": {10, 15, 20, 25}, \"y\": \"z\"}`. If both arguments are sets, then this function checks if every element of `sub` is a member of `super`, but does not attempt to recurse. If both arguments are arrays, then this function checks if `sub` appears contiguously in order within `super`, and also does not attempt to recurse. If `super` is array and `sub` is set, then this function checks if `super` contains every element of `sub` with no consideration of ordering, and also does not attempt to recurse.") { args ->
            val sup = args[0]; val sub = args[1]
            val sameKind = (sup is Obj && sub is Obj) || (sup is SetV && sub is SetV) || (sup is Arr && (sub is Arr || sub is SetV))
            if (!sameKind) throw OperandTypeException("both arguments object.subset must be of the same type or array and set")
            Bool(isSubset(sup, sub))
        },
    ) + JsonPaths.all + JsonPatch.all
}
