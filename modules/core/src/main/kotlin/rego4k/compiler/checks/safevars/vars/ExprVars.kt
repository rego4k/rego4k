package rego4k.compiler.checks.safevars.vars

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.parts
import rego4k.ast.traversals.walk
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The vars of the expressions of one check. It keeps the safety vars and all the vars of each expression that it
 * examined. A check examines a nested body, for example an operand of `or` or a `not { }` body, again with each body
 * around it. With one [ExprVars] for the whole check, the walk of each expression occurs only one time. Thus the time of
 * the check grows linearly with the depth of the nesting, and not with its square.
 */
@Rego4kVolatile class ExprVars {
    private val safety = IdentityHashMap<Expr, Set<String>>(4)
    private val all = IdentityHashMap<Expr, Set<String>>(4)

    /**
     * The vars of [e] that must be safe: the vars outside closures, and the vars of an operand of `not`, `and` or `or`
     * without braces. It is deep-recursive, so a chain of 10000 `and` does not overflow the stack.
     */
    fun safetyVars(e: Expr): Set<String> = safetyVarsOf(e)

    private val safetyVarsOf = DeepRecursiveFunction<Expr, Set<String>> { x ->
        safety[x] ?: mutableSetOf<String>().also { out ->
            when (val k = x.kind) {
                is TermExpr -> vars(k.term, VarWalk.SAFETY, out)
                is SomeDecl, is Block -> {}
                is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { vars(it, VarWalk.SAFETY, out) }
                is Every -> vars(k.domain, VarWalk.SAFETY, out)
                is Logic -> listOf(k.left, k.right).forEach { if (it.kind !is Block) out += callRecursive(it) }
                is Not -> if (k.expr.kind !is Block) out += callRecursive(k.expr)
            }
            x.with.forEach { withVars(it, out) }
            safety[x] = out
        }
    }

    /** All the vars in the closures of [e], at any depth. A `not { }` body is a closure, but `not expr` is not. */
    fun closureVars(e: Expr): Set<String> {
        val out = mutableSetOf<String>()
        fun closures(t: Term) = walk(t) { part ->
            when (part) {
                is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> { allVars(part, out); emptyList() }
                is Var, is Scalar -> emptyList()
                is Ref -> listOf(part.head) + part.path
                is ArrayTerm -> part.items
                is SetTerm -> part.items
                is ObjectTerm -> part.entries.flatMap { it.toList() }
                is Call -> part.args
            }
        }
        when (val k = e.kind) {
            is TermExpr -> closures(k.term)
            is SomeDecl -> {}
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach(::closures)
            is Every -> { closures(k.domain); k.body.forEach { out += allVars(it) } }
            is Block -> k.body.forEach { out += allVars(it) }
            is Logic -> { out += allVars(k.left); out += allVars(k.right) }
            is Not -> out += if (k.expr.kind is Block) allVars(k.expr) else closureVars(k.expr)
        }
        e.with.forEach { closures(it.target); closures(it.value) }
        return out
    }

    /** All the vars of [t], in closures too. */
    fun allVars(t: Term, out: MutableSet<String>) = walk<Any>(t) { part -> if (part is Expr) { out += allVars(part); emptyList() } else termParts(part as Term, out) }

    /** All the vars of [e]: the vars of its kind, of nested bodies and of its `with` modifiers. */
    fun allVars(e: Expr): Set<String> = allVarsOf(e)

    /** The function of [allVars]. It is deep-recursive, so 10000 nested bodies do not overflow the stack. */
    private val allVarsOf = DeepRecursiveFunction<Expr, Set<String>> { e ->
        all[e] ?: mutableSetOf<String>().also { out ->
            walk<Any>(e) { part ->
                when {
                    part === e -> e.parts()
                    part is Expr -> { out += callRecursive(part); emptyList() }
                    else -> termParts(part as Term, out)
                }
            }
            all[e] = out
        }
    }

    /** Adds [t] to [out] if it is a var. Returns the parts of [t]. The names of the functions that it calls are not vars. */
    private fun termParts(t: Term, out: MutableSet<String>): List<Any> = when (t) {
        is Var -> { out += t.name; emptyList() }
        is Scalar -> emptyList()
        is Ref -> listOf(t.head) + t.path
        is ArrayTerm -> t.items
        is SetTerm -> t.items
        is ObjectTerm -> t.entries.flatMap { it.toList() }
        is Call -> t.args
        is TemplateString -> t.parts.filter { it is Term || it is Expr }
        is ArrayCompr -> listOf(t.head) + t.body
        is SetCompr -> listOf(t.head) + t.body
        is ObjectCompr -> listOf(t.key, t.value) + t.body
    }
}
