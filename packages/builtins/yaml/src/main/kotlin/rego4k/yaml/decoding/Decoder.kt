package rego4k.yaml.decoding

import rego4k.builtins.BuiltinException
import rego4k.yaml.golang.GoValue
import rego4k.yaml.golang.goQuote
import rego4k.yaml.golang.goSyntax
import rego4k.yaml.nodes.Node
import rego4k.yaml.scalars.BINARY_TAG
import rego4k.yaml.scalars.MAP_TAG
import rego4k.yaml.scalars.MERGE_TAG
import rego4k.yaml.scalars.SEQ_TAG
import rego4k.yaml.scalars.STR_TAG
import rego4k.yaml.scalars.resolve
import java.util.Base64

/**
 * Decodes a [Node] into a Go `interface{}`, as go-yaml's decoder does.
 * - A mapping becomes a `map[string]interface{}` if each key is a string, else a `map[interface{}]interface{}`.
 * - A merge key `<<` adds the entries of a mapping, or of a sequence of mappings, that the mapping does not have.
 * - A mapping must not have two keys with the same text.
 * - An alias decodes its anchored node again. A document with too many aliases is an error ("billion laughs").
 *
 * A function returns null if the node is not good for its target. Then the document is an error, with all the
 * messages of the bad nodes.
 */
class Decoder {
    private val typeErrors = mutableListOf<String>()
    private var decodeCount = 0
    private var aliasCount = 0
    private var aliasDepth = 0
    private val activeAliases = HashSet<Node.Alias>()

    /** The keys that a mapping and its merges have already set, while the decoder merges into the mapping. */
    private var mergedKeys: MutableSet<GoValue>? = null

    fun decodeDocument(node: Node): GoValue {
        count()
        val value = decode(node)
        if (typeErrors.isNotEmpty()) throw BuiltinException("yaml: unmarshal errors:\n  " + typeErrors.joinToString("\n  "))
        return value ?: GoValue.Nil
    }

    fun decode(node: Node): GoValue? = decodeNode(node)

    /**
     * Decodes a node. A [DeepRecursiveFunction] keeps the nested calls on the heap, not on the stack, so a document can
     * have any depth of nesting. OPA rejects a depth of more than 10000, and rego4k accepts it.
     */
    private val decodeNode = DeepRecursiveFunction<Node, GoValue?> { node ->
        count()
        when (node) {
            is Node.Alias -> alias(node) { callRecursive(node.target) }
            is Node.Scalar -> scalar(node)
            is Node.Sequence -> GoValue.Slice(node.items.mapNotNull { callRecursive(it) })
            is Node.Mapping -> if (uniqueKeys(node)) {
                val stringKeys = node.entries.all { it.key.shortTag == STR_TAG || it.key.shortTag == MERGE_TAG }
                val entries = LinkedHashMap<GoValue, GoValue>()
                fill(node, entries, stringKeys)
                GoValue.Map(entries, stringKeys)
            } else null
        }
    }

    /** The scalar of a `map[string]interface{}` key: the text of the scalar, not its value. A null is not good. */
    private fun decodeString(node: Node): GoValue? {
        count()
        return when (node) {
            is Node.Alias -> alias(node) { decodeString(node.target) }
            is Node.Scalar -> when (val value = scalar(node)) {
                GoValue.Nil -> null
                else -> if (node.tag == BINARY_TAG) value else GoValue.Str(node.value)
            }
            is Node.Sequence -> typeError(node)
            is Node.Mapping -> if (uniqueKeys(node)) typeError(node) else null
        }
    }

    private fun scalar(node: Node.Scalar): GoValue {
        if (node.tag == STR_TAG) return GoValue.Str(node.value)
        val resolved = resolve(node.tag, node.value)
        return if (resolved.tag == BINARY_TAG) GoValue.Str(String(base64(resolved.value as GoValue.Str))) else resolved.value
    }

    /** Go's `base64.StdEncoding`: the padding is necessary, and line breaks are ignored. */
    private fun base64(text: GoValue.Str): ByteArray {
        val encoded = text.value.replace("\r", "").replace("\n", "")
        if (encoded.length % 4 != 0) throw BuiltinException("yaml: !!binary value contains invalid base64 data")
        return try {
            Base64.getDecoder().decode(encoded)
        } catch (_: IllegalArgumentException) {
            throw BuiltinException("yaml: !!binary value contains invalid base64 data")
        }
    }

    /** Adds the entries of the [mapping] to [entries], then the entries of its merge key. */
    private suspend fun DeepRecursiveScope<Node, GoValue?>.fill(mapping: Node.Mapping, entries: MutableMap<GoValue, GoValue>, stringKeys: Boolean) {
        val merged = mergedKeys
        mergedKeys = null
        var merge: Node? = null
        for (entry in mapping.entries) {
            if (isMerge(entry.key)) {
                merge = entry.value
                continue
            }
            val key = (if (stringKeys) decodeString(entry.key) else callRecursive(entry.key)) ?: continue
            val unhashable = key is GoValue.Slice || key is GoValue.Map
            if (merged != null) {
                if (unhashable) throw BuiltinException("yaml: runtime error: hash of unhashable type ${key.typeName}")
                if (!merged.add(key)) continue
            }
            if (unhashable) throw BuiltinException("yaml: invalid map key: ${goSyntax(key)}")
            callRecursive(entry.value)?.let { entries[key] = it }
        }
        mergedKeys = merged
        if (merge != null) merge(mapping, merge, entries, stringKeys)
    }

    private suspend fun DeepRecursiveScope<Node, GoValue?>.merge(parent: Node.Mapping, merge: Node, entries: MutableMap<GoValue, GoValue>, stringKeys: Boolean) {
        val outer = mergedKeys
        if (outer == null) mergedKeys = parent.entries.mapNotNullTo(HashSet()) { callRecursive(it.key) }
        when (merge) {
            is Node.Mapping -> fillMerged(merge, entries, stringKeys)
            is Node.Alias -> if (merge.target is Node.Mapping) fillMerged(merge, entries, stringKeys) else throw mergeError()
            is Node.Sequence -> for (item in merge.items) {
                if ((if (item is Node.Alias) item.target else item) !is Node.Mapping) throw mergeError()
                fillMerged(item, entries, stringKeys)
            }
            else -> throw mergeError()
        }
        mergedKeys = outer
    }

    /** Adds the entries of a merged mapping, or of the alias of a mapping. */
    private suspend fun DeepRecursiveScope<Node, GoValue?>.fillMerged(node: Node, entries: MutableMap<GoValue, GoValue>, stringKeys: Boolean) {
        count()
        when (node) {
            is Node.Alias -> alias(node) { fillMerged(node.target, entries, stringKeys) }
            is Node.Mapping -> if (uniqueKeys(node)) fill(node, entries, stringKeys)
            else -> error("only a mapping can be merged")
        }
    }

    private fun mergeError() = BuiltinException("yaml: map merge requires map or sequence of maps as the value")

    private fun isMerge(node: Node) = node is Node.Scalar && node.value == "<<" && node.tag == MERGE_TAG

    private inline fun <T> alias(alias: Node.Alias, decode: () -> T): T {
        if (!activeAliases.add(alias)) throw BuiltinException("yaml: anchor '${alias.name}' value contains itself")
        aliasDepth++
        val value = decode()
        aliasDepth--
        activeAliases.remove(alias)
        return value
    }

    /** go-yaml compares the keys of a mapping by their kind and their text, before it resolves them. */
    private fun uniqueKeys(mapping: Node.Mapping): Boolean {
        val keys = mapping.entries.map { it.key::class to text(it.key) }
        if (keys.toSet().size == keys.size) return true
        for (i in keys.indices) for (j in i + 1 until keys.size) {
            if (keys[i] == keys[j]) {
                val (first, second) = mapping.entries[i].key to mapping.entries[j].key
                typeErrors.add("line ${second.line}: mapping key ${goQuote(text(second))} already defined at line ${first.line}")
            }
        }
        return false
    }

    /** The text of a node, as go-yaml's `Node.Value`: the name of an alias, and empty for a collection. */
    private fun text(node: Node) = when (node) {
        is Node.Scalar -> node.value
        is Node.Alias -> node.name
        else -> ""
    }

    /** A collection cannot be a string. go-yaml gives its text (empty) only if it has a tag that is not for a collection. */
    private fun typeError(collection: Node): GoValue? {
        val text = if (collection.shortTag == SEQ_TAG || collection.shortTag == MAP_TAG) "" else " ``"
        typeErrors.add("line ${collection.line}: cannot unmarshal ${collection.shortTag}$text into string")
        return null
    }

    /** go-yaml counts the decoded nodes, and the nodes that it decodes for an alias. Too many of these are an error. */
    private fun count() {
        decodeCount++
        if (aliasDepth > 0) aliasCount++
        if (aliasCount > 100 && decodeCount > 1000 && aliasCount.toDouble() / decodeCount > allowedAliasRatio()) {
            throw BuiltinException("yaml: document contains excessive aliasing")
        }
    }

    /** 0.99 for up to 400000 decoded nodes, then less, to 0.10 for 4000000 decoded nodes. */
    private fun allowedAliasRatio(): Double = when {
        decodeCount <= 400_000 -> 0.99
        decodeCount >= 4_000_000 -> 0.10
        else -> 0.99 - 0.89 * ((decodeCount - 400_000).toDouble() / 3_600_000)
    }
}
