package rego4k.compiler.resolution

import rego4k.optins.Rego4kVolatile

/**
 * The local names of a body, and of the bodies that enclose it ([parent]). Each local maps to its unique name.
 * A rule body or a query has no parent. Comprehensions, `every` bodies, blocks and `and`/`or` operands are nested scopes.
 */
@Rego4kVolatile class Scope(val parent: Scope?) {
    private val names = HashMap<String, String>()

    /** The unique names of the locals of this scope: the values of [names]. */
    private val uniqueNames = HashSet<String>()

    /** Declares the local [name] in this scope, with its [unique] name. */
    fun declare(name: String, unique: String) {
        names.put(name, unique)?.let { if (it != unique) uniqueNames -= it }
        uniqueNames += unique
    }

    /** The unique name of the local [name] of this scope. The scope must have it. */
    fun local(name: String): String = names.getValue(name)

    fun lookup(name: String): String? = scopes().firstNotNullOfOrNull { it.names[name] }

    /**
     * True if [unique] is the unique name of a local in this scope or in a scope that encloses it. A set of the unique
     * names of each scope answers it, so the check of a var does not copy the names of the scopes.
     */
    fun hasLocal(unique: String): Boolean = scopes().any { unique in it.uniqueNames }

    /** This scope and the scopes that enclose it, from the inside out. A loop walks them, so a deep nesting does not overflow the stack. */
    private fun scopes() = generateSequence(this) { it.parent }
}

/** The counter for the unique names that the compiler makes: `x$1`, `$head2`, ... One counter serves a whole compile. */
@Rego4kVolatile class UniqueNames {
    private var next = 0
    fun next() = next++
}
