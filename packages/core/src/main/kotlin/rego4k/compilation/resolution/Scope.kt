package rego4k.compilation.resolution

/**
 * The local names of a body, and of the bodies that enclose it ([parent]). Each local maps to its unique name.
 * A rule body or a query has no parent. Comprehensions, `every` bodies, blocks and `and`/`or` operands are nested scopes.
 */
internal class Scope(val parent: Scope?) {
    val names = HashMap<String, String>()

    fun lookup(name: String): String? = names[name] ?: parent?.lookup(name)

    /** The unique names of the locals in this scope and in all the scopes that enclose it. */
    fun allNames(): Set<String> = names.values.toSet() + parent?.allNames().orEmpty()
}

/** The counter for the unique names that the compiler makes: `x$1`, `$arg2`, ... One counter serves a whole compile. */
internal class UniqueNames {
    private var next = 0
    fun next() = next++
}
