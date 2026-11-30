package rego4k.yaml.nodes

/**
 * A node of a YAML document, as go-yaml's parser makes it (`yaml.Node`).
 *
 * The tag is a short tag, for example `!!str`, `!!int` or `!foo`. If a scalar has no explicit tag, the parser
 * resolves its tag from its style and its text: `!!str` for a quoted scalar, and for a plain scalar the tag of the
 * value that the text gives (`!!int` for `0x1F`). [line] starts at 1.
 */
sealed class Node {
    abstract val line: Int

    /** The tag that the decoder uses: an alias has the tag of its anchored node. */
    abstract val shortTag: String

    /** A scalar. A [plain] scalar has no quotes and is not a literal or folded block. */
    class Scalar(var tag: String, val value: String, val plain: Boolean, val explicitTag: Boolean, override val line: Int) : Node() {
        override val shortTag get() = tag
    }

    class Sequence(val tag: String, val items: MutableList<Node>, override val line: Int) : Node() {
        override val shortTag get() = tag
    }

    /** The [entries] in the order of the document. A mapping can have the same key more than one time. */
    class Mapping(val tag: String, val entries: MutableList<Entry>, override val line: Int) : Node() {
        override val shortTag get() = tag
    }

    /** A reference to the node with the anchor [name]. */
    class Alias(val name: String, val target: Node, override val line: Int) : Node() {
        override val shortTag get() = target.shortTag
    }

    class Entry(val key: Node, var value: Node)
}
