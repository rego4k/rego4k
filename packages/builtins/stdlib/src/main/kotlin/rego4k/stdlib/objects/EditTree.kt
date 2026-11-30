package rego4k.stdlib.objects

import rego4k.values.*

/**
 * A port of OPA's `internal/edittree`, which `json.patch` uses. An edit tree holds a value and the edits of its children,
 * so that a patch changes only the parts that it touches. The errors have the messages of OPA.
 *
 * A child of an object or a set that a patch deletes stays as a tombstone. Thus a later patch that goes through the
 * deleted key fails ("cannot unfold the already deleted scalar node"), but a patch can insert the key again.
 * This port keeps the elements of an array in a list. OPA reads an element that no patch touched from the original
 * array, with its original index, so OPA can give a different element after an insertion before it.
 */
internal class EditTree(private var value: Value?) {
    class EditError(message: String) : Exception(message)

    /** An edit of a child of an object or a set. A null [tree] is a deleted child. */
    private class Edit(val key: Value, val tree: EditTree?, val composite: Boolean)

    private val edits = LinkedHashMap<Value, Edit>()
    private var elements: MutableList<EditTree>? = elementsOf(value)

    private fun elementsOf(v: Value?) = (v as? Arr)?.items?.mapTo(ArrayList()) { EditTree(it) }

    private fun reset(v: Value?) {
        value = v
        edits.clear()
        elements = elementsOf(v)
    }

    /** OPA's `Render`: the value with the edits. A deleted root has no value. */
    fun render(): Value? {
        val v = value ?: return null
        return when (v) {
            is Obj -> if (edits.isEmpty()) v else Obj(
                v.entries.filter { it.key !in edits }.map { it.key to it.value } +
                    edits.values.mapNotNull { e -> e.tree?.let { e.key to it.render()!! } },
            )
            is SetV -> if (edits.isEmpty()) v else SetV(v.filter { it !in edits } + edits.values.mapNotNull { it.tree?.render() })
            is Arr -> Arr(elements!!.map { it.render()!! })
            else -> v
        }
    }

    /** OPA's `InsertAtPath`. A null [inserted] is the render of a deleted root. */
    fun insertAtPath(path: List<Value>, inserted: Value?) {
        val v = inserted ?: throw EditError("cannot insert nil value into EditTree")
        if (path.isEmpty()) return reset(v)
        unfold(path.dropLast(1)).insert(path.last(), v)
    }

    /** OPA's `DeleteAtPath`. */
    fun deleteAtPath(path: List<Value>) {
        if (path.isEmpty()) {
            if (value == null) throw EditError("deleted node encountered during delete operation")
            return reset(null)
        }
        unfold(path.dropLast(1)).delete(path.last())
    }

    /** OPA's `RenderAtPath`. */
    fun renderAtPath(path: List<Value>): Value? = unfold(path).render()

    /** A composite key in a set: OPA renders the set and forgets its edits. */
    private fun collapse() = reset(render())

    private fun insert(key: Value, v: Value): EditTree {
        val current = value ?: throw EditError("deleted node encountered during insert operation")
        return when (current) {
            is Obj -> putEdit(key, v)
            is SetV -> {
                if (key != v) throw EditError("set key ${RegoText.format(key)} does not equal value to be inserted ${RegoText.format(v)}")
                if (isComposite(key)) collapse()
                putEdit(key, v)
            }
            is Arr -> {
                val list = elements!!
                val i = toIndex(list.size, key)
                if (i < 0 || i > list.size) throw EditError("index for array insertion out of bounds")
                EditTree(v).also { list.add(i, it) }
            }
            else -> throw EditError("expected composite type, found value: ${RegoText.format(current)} (type: ${goType(current)})")
        }
    }

    private fun putEdit(key: Value, v: Value): EditTree {
        edits.remove(key)
        return EditTree(v).also { edits[key] = Edit(key, it, isComposite(v)) }
    }

    private fun delete(key: Value) {
        val current = value ?: throw EditError("deleted node encountered during delete operation")
        when (current) {
            is Obj, is SetV -> {
                if (current is SetV && isComposite(key)) collapse()
                val edit = edits[key]
                if (edit != null && edit.tree == null) {
                    val kind = if (edit.composite) "composite" else "scalar"
                    throw EditError("cannot delete the already deleted $kind node for key ${RegoText.format(key)}")
                }
                val child = edit?.tree?.render() ?: (value as? Obj)?.get(key) ?: (value as? SetV)?.takeIf { key in it }?.let { key }
                    ?: throw EditError("cannot delete child key ${RegoText.format(key)} that does not exist")
                edits.remove(key)
                edits[key] = Edit(key, null, isComposite(child))
            }
            is Arr -> {
                val list = elements!!
                val i = toIndex(list.size, key)
                if (i < 0 || i > list.size - 1) throw EditError("index for array delete out of bounds")
                list.removeAt(i)
            }
            else -> throw EditError("expected composite type, found value: ${RegoText.format(current)} (type: ${goType(current)})")
        }
    }

    /** OPA's `Unfold`: the edit tree of the child at [path]. */
    private fun unfold(path: List<Value>): EditTree {
        if (path.isEmpty()) return this
        val current = value ?: throw EditError("nil value encountered where composite value was expected")
        val key = path[0]
        val rest = path.drop(1)
        return when (current) {
            is Obj, is SetV -> {
                if (current is SetV && isComposite(key)) collapse()
                val edit = edits[key]
                if (edit != null) {
                    val kind = if (edit.composite) "composite" else "scalar"
                    (edit.tree ?: throw EditError("cannot unfold the already deleted $kind node for key ${RegoText.format(key)}")).unfold(rest)
                } else {
                    val v = value
                    val child = (v as? Obj)?.get(key) ?: (v as? SetV)?.takeIf { key in it }?.let { key }
                        ?: throw EditError(
                            if (v is Obj) "path ${RegoText.format(key)} does not exist in object term ${RegoText.format(v)}"
                            // OPA writes the ref of the key here, and a ref of one string has no quotes.
                            else "path ${(key as? Str)?.value ?: RegoText.format(key)} does not exist in set term ${RegoText.format(v!!)}",
                        )
                    insert(key, child).unfold(rest)
                }
            }
            is Arr -> {
                val list = elements!!
                val i = toIndex(list.size, key)
                if (i !in list.indices) throw EditError("path $i does not exist in array term ${RegoText.format(current)}")
                list[i].unfold(rest)
            }
            else -> throw EditError("expected composite type for path ${RegoText.format(key)}, found value: ${RegoText.format(current)} (type: ${goType(current)})")
        }
    }

    companion object {
        private fun isComposite(v: Value) = v is Obj || v is SetV || v is Arr

        /** The Go type of a scalar in OPA's AST, for the messages. */
        private fun goType(v: Value) = when (v) {
            is Str -> "ast.String"
            is Num -> "ast.Number"
            is Bool -> "ast.Boolean"
            else -> "ast.Null"
        }

        /** OPA's `toIndex`: an integer, or a string of an integer without leading zeros, or `-` for the end. */
        private fun toIndex(length: Int, key: Value): Int = when (key) {
            is Num -> key.text.toIntOrNull() ?: throw EditError("invalid number type for indexing")
            is Str -> when {
                key.value == "-" -> length
                else -> {
                    val i = key.value.toIntOrNull() ?: throw EditError("invalid string for indexing")
                    if (key.value != "0" && key.value.startsWith("0")) throw EditError("leading zeros are not allowed in JSON paths")
                    i
                }
            }
            else -> throw EditError("invalid type for indexing")
        }
    }
}
