package rego4k.lsp.resolution

import rego4k.ast.Import
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.builtins.Builtins
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The names that the rules of one module can use without a declaration, as in OPA: `data`, `input`, the [imports], and
 * the first name of the head of each rule of the package, in each module of the package ([ruleNames]).
 */
@Rego4kVolatile class Globals(val packagePath: List<String>, val ruleNames: Set<String>, imports: List<Import>, val builtins: Builtins) {
    /** The imports of `data` and `input`. The imports of `future` and `rego` do not give names. */
    val imports = imports.filter { (it.path.head as? Var)?.name in setOf("data", "input") }

    /** The import that gives the global [name], or null. As in OPA, the last import with the name wins. */
    fun import(name: String): Import? = imports.lastOrNull { it.name == name }

    /** The data path that the global [name] refers to, or null if the name is not a global with a data path. */
    fun dataPath(name: String): List<String>? {
        val import = import(name)
        return when {
            import != null -> staticPath(import.path)?.takeIf { it.first() == "data" }
            name == "data" -> listOf("data")
            name in ruleNames -> packagePath + name
            else -> null
        }
    }

    /** True if [name] refers to a global: `input`, an import, `data` or a rule of the package. */
    fun isGlobal(name: String) = name == "input" || imports.any { it.name == name } || dataPath(name) != null
}

/**
 * The names of the head and of the string keys at the start of [ref], up to its first key that is not a string. For
 * example, `data.users[x].name` gives `[data, users]`. If the head is not a var, the result is null.
 */
@Rego4kVolatile fun staticPath(ref: Ref): List<String>? {
    val head = (ref.head as? Var)?.name ?: return null
    return listOf(head) + ref.path.asSequence().map { ((it as? Scalar)?.value as? Str)?.value }.takeWhile { it != null }.filterNotNull()
}
