package rego4k.compiler.compiled

/** A node of the rule tree (see [CompiledPolicy]): the rules at one path of the data document, and the child paths. */
class RuleNode {
    val rules = mutableListOf<CompiledRule>()

    /** If true, a module declares this package. Thus the package exists in the data document, and its value can be `{}`. */
    var isPackage = false

    val children = linkedMapOf<String, RuleNode>()

    /** The child node [name]. If it does not exist, this function makes it. */
    fun child(name: String) = children.getOrPut(name) { RuleNode() }

    /** The node at [path] below this node, or null if there is no node there. */
    fun find(path: List<String>): RuleNode? = path.fold(this as RuleNode?) { n, s -> n?.children?.get(s) }
}
