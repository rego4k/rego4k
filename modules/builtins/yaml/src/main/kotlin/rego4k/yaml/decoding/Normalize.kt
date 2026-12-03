package rego4k.yaml.decoding

import rego4k.builtins.BuiltinException
import rego4k.yaml.nodes.Node
import rego4k.yaml.scalars.MERGE_TAG
import rego4k.yaml.scalars.SEQ_TAG
import rego4k.yaml.scalars.STR_TAG
import rego4k.yaml.scalars.TIMESTAMP_TAG
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Changes the node tree of a document before the decoder decodes it, as OPA does (`internal/yaml`). Thus documents
 * that go-yaml v2 accepted have the same value with go-yaml v3:
 * - A plain timestamp, for example `2001-12-14`, stays a string.
 * - Two or more merge keys of a mapping become one merge key with a sequence.
 * - If a mapping has two keys with the same JSON text, the first key gets the value of the last key.
 */
fun normalize(root: Node) {
    val visited = Collections.newSetFromMap(IdentityHashMap<Node, Boolean>())
    val pending = ArrayDeque(listOf(root))
    while (pending.isNotEmpty()) {
        val node = pending.removeLast()
        if (!visited.add(node)) continue
        when (node) {
            is Node.Scalar -> if (node.tag == TIMESTAMP_TAG && node.plain && !node.explicitTag) node.tag = STR_TAG
            is Node.Sequence -> pending.addAll(node.items)
            is Node.Mapping -> {
                collapseMergeKeys(node)
                removeDuplicateKeys(node)
                node.entries.forEach { pending.add(it.key); pending.add(it.value) }
            }
            is Node.Alias -> pending.add(node.target)
        }
    }
}

/** go-yaml v3 rejects a repeated merge key. go-yaml v2 merged the values in order, as `<<: [a, b]` does. */
private fun collapseMergeKeys(mapping: Node.Mapping) {
    val merges = mapping.entries.filter { (it.key as? Node.Scalar)?.tag == MERGE_TAG }
    val values = merges.flatMap { (it.value as? Node.Sequence)?.items ?: listOf(it.value) }
    if (merges.isEmpty() || values.size < 2) return
    val first = merges.first()
    mapping.entries.removeAll { it in merges && it !== first }
    first.value = Node.Sequence(SEQ_TAG, values.toMutableList(), 0)
}

/** go-yaml v3 rejects a duplicate key. The keys are the same if they have the same text in JSON: `1` and `"1"`. */
private fun removeDuplicateKeys(mapping: Node.Mapping) {
    val firstByText = HashMap<String, Node.Entry>()
    mapping.entries.removeAll { entry ->
        val text = jsonKeyText(entry.key) ?: return@removeAll false
        val first = firstByText.putIfAbsent(text, entry) ?: return@removeAll false
        first.value = entry.value
        true
    }
}

/** The JSON text of a scalar key that is not a merge key, or null if it has none. */
private fun jsonKeyText(key: Node): String? {
    if (key !is Node.Scalar || key.tag == MERGE_TAG) return null
    return try {
        keyString(Decoder().decode(key) ?: return null)
    } catch (_: BuiltinException) {
        null
    }
}
