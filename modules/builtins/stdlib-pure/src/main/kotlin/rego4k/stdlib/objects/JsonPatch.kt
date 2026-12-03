package rego4k.stdlib.objects

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ObjectType
import rego4k.builtins.*
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The builtins `json.patch` (RFC 6902, a port of `applyPatches` in OPA's `json.go`) and `json.pointer_escape`. */
object JsonPatch {
    private fun Obj.attribute(name: String): Value = this[name] ?: throw BuiltinException("missing required attribute '$name'")

    /** Applies the [patches] to [doc]. If a patch deletes the root, the result is undefined (OPA crashes). */
    @Rego4kVolatile fun apply(doc: Value, patches: List<Value>): Value? {
        val tree = EditTree(doc)
        for (patch in patches) {
            if (patch !is Obj) throw BuiltinException("must be an array of JSON-Patch objects, but at least one element is not an object")
            val pathValue = patch.attribute("path")
            val op = patch.attribute("op") as? Str
                ?: throw BuiltinException("attribute 'op' must be a string but found: ${patch.attribute("op").typeName}")
            val path = JsonPaths.parsePath(pathValue)
            when (op.value) {
                "add" -> tree.insertAtPath(path, patch.attribute("value"))
                "remove" -> tree.deleteAtPath(path)
                "replace" -> {
                    tree.deleteAtPath(path)
                    tree.insertAtPath(path, patch.attribute("value"))
                }
                "move" -> {
                    val from = JsonPaths.parsePath(patch.attribute("from"))
                    val chunk = tree.renderAtPath(from)
                    tree.deleteAtPath(from)
                    tree.insertAtPath(path, chunk)
                }
                "copy" -> tree.insertAtPath(path, tree.renderAtPath(JsonPaths.parsePath(patch.attribute("from"))))
                "test" -> {
                    val chunk = tree.renderAtPath(path)
                    val expected = patch.attribute("value")
                    if (chunk != expected) throw BuiltinException(
                        "value from EditTree != patch value.\n\nExpected: ${RegoText.format(expected)}\n\nFound: ${chunk?.let(RegoText::format) ?: "<nil>"}"
                    )
                }
                else -> throw BuiltinException("unrecognized op: '${op.value}'")
            }
        }
        return tree.render()
    }

    val all = listOf(
        Builtin.Pure("json.pointer_escape", Type.function("token" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Escapes a string so it can be used as one reference token of a JSON Pointer, as defined in RFC6901. The characters `~` and `/` are replaced with `~0` and `~1`. For example: `json.pointer_escape(\"a/b~c\")` results in `\"a~1b~0c\"`.") { args -> Str(args.str(0).replace("~", "~0").replace("/", "~1")) },
        Builtin.Pure("json.patch", Type.function("target" to Type.ANY, "patches" to Type.arrayOf(ObjectType(listOf(Str("op") to ScalarType.STRING, Str("path") to Type.ANY), (Type.ANY to Type.ANY))), result = "output" to Type.ANY), description = "Patches an object according to RFC6902. For example: `json.patch({\"a\": {\"foo\": 1}}, [{\"op\": \"add\", \"path\": \"/a/bar\", \"value\": 2}])` results in `{\"a\": {\"foo\": 1, \"bar\": 2}`. The patches are applied atomically: if any of them fails, the result will be undefined. Additionally works on sets, where a value contained in the set is considered to be its path.") { args ->
            try { apply(args[0], args.arr(1).items) } catch (e: EditTree.EditError) { throw BuiltinException(e.message!!) }
        },
    )
}
