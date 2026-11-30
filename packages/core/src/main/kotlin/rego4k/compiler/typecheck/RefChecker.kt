package rego4k.compiler.typecheck

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.errors.RegoException
import rego4k.types.FunctionType
import rego4k.types.Type
import rego4k.types.keys
import rego4k.types.select
import rego4k.types.values

/**
 * Examines the refs of one expression (`refChecker` in OPA): each key of a ref must be a key that the value can have.
 * For example, `input.a[0].b` is an error if `input.a` is an object. A var in a ref gets the type of the keys.
 * The check does not enter comprehensions and `with` modifiers: the type checker examines them in other ways.
 */
internal class RefChecker(private val env: TypeEnv, private val subjects: Map<String, Term>) {
    val errors = mutableListOf<RegoException>()

    fun visit(e: Expr) {
        when (val k = e.kind) {
            is TermExpr -> k.term.let { t -> if (t is Call) t.args.forEach { visit(it, e.location) } else visit(t, e.location) }
            is Not -> visit(k.expr)
            // As in OPA, the check enters the body of `every`, but the type checker does not examine the body otherwise.
            is Every -> { listOfNotNull(k.key, k.value, k.domain).forEach { visit(it, e.location) }; k.body.forEach(::visit) }
            is Logic -> { visit(k.left); visit(k.right) }
            is Block -> k.body.forEach(::visit)
            is SomeIn, is SomeDecl -> {}
        }
    }

    private fun visit(t: Term, location: Location?) {
        when (t) {
            is Ref -> {
                check(t, location)?.let { errors += it }
                visit(t.head, location)
                t.path.forEach { visit(it, location) }
            }
            is ArrayTerm -> t.items.forEach { visit(it, location) }
            is SetTerm -> t.items.forEach { visit(it, location) }
            is ObjectTerm -> t.entries.forEach { (k, v) -> visit(k, location); visit(v, location) }
            is Call -> t.args.forEach { visit(it, location) }
            is Var, is Scalar, is TemplateString, is ArrayCompr, is SetCompr, is ObjectCompr -> {}
        }
    }

    private fun check(ref: Ref, location: Location?): RegoException? {
        if (env.refType(ref) is FunctionType) return functionAsRef(location, ref, subjects)
        return checkRef(env, env.tree, listOf(ref.head) + ref.path, 0, ref, location)
    }

    private fun checkRef(curr: TypeEnv, node: TypeTree, terms: List<Term>, idx: Int, ref: Ref, location: Location?): RegoException? {
        if (idx == terms.size) return null
        val head = terms[idx]
        // The first two keys of a ref into the rule tree are names. OPA moves a ref in a ref into a var before the check.
        if ((idx == 1 || idx == 2) && head !is Var && head !is Ref && !(head is Scalar && head.value is rego4k.values.Str)) return undefinedRef(location, ref, subjects)
        if (head is Var && idx != 0) {
            val t = keys(env.extent(node))
            val exist = env.type(head)
            if (exist != null) { if (!unifies(t, exist)) return undefinedRef(location, ref, subjects) } else env.putVar(head.name, t)
        }
        val key = if (idx == 0) (head as? Var)?.let { rego4k.values.Str(it.name) } else (head as? Scalar)?.value
        val child = key?.let { node.children[it] }
        if (child == null) {
            val next = curr.next
            return when {
                next != null -> checkRef(next, next.tree, terms, 0, ref, location)
                (terms[0] as? Var)?.name in TypeEnv.ROOTS -> if (idx != 0) {
                    node.children.values.forEach { checkRef(curr, it, terms, idx + 1, ref, location) }
                    null
                } else checkLeaf(Type.ANY, terms, 1, ref, location)
                else -> checkLeaf(Type.ANY, terms, 0, ref, location)
            }
        }
        if (child.isLeaf) return checkLeaf(child.type, terms, idx + 1, ref, location)
        return checkRef(curr, child, terms, idx + 1, ref, location)
    }

    private fun checkLeaf(t: Type?, terms: List<Term>, idx: Int, ref: Ref, location: Location?): RegoException? {
        if (idx == terms.size) return null
        val head = terms[idx]
        if (isEmptyCollection(t)) {
            // A constant key cannot be in an empty collection. A var key iterates over nothing.
            if (head is Scalar) return undefinedRef(location, ref, subjects)
            if (head is Var) {
                val exist = env.type(head)
                val keys = keys(t)
                if (exist == null) env.putVar(head.name, Type.ANY) else if (keys != null && !unifies(exist, keys)) return undefinedRef(location, ref, subjects)
            }
            return null
        }
        val keys = keys(t) ?: return undefinedRef(location, ref, subjects)
        when (head) {
            is Var -> {
                val exist = env.type(head)
                if (exist != null) { if (!unifies(exist, keys)) return undefinedRef(location, ref, subjects) } else env.putVar(head.name, keys)
            }
            is Ref -> env.refType(head)?.let { if (!unifies(it, keys)) return undefinedRef(location, ref, subjects) }
            is ArrayTerm, is ObjectTerm, is SetTerm -> if (!unify1(env, head, keys, false)) return undefinedRef(location, ref, subjects)
            is Scalar -> {
                val child = select(t, head.value)
                return if (child == null) undefinedRef(location, ref, subjects) else checkLeaf(child, terms, idx + 1, ref, location)
            }
            else -> {}
        }
        return checkLeaf(values(t), terms, idx + 1, ref, location)
    }
}
