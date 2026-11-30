package rego4k.compiler.typecheck

import rego4k.ast.Body
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.terms.*
import rego4k.ast.traversals.terms
import rego4k.errors.RegoException
import rego4k.types.FunctionType
import rego4k.types.ObjectType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.values.Str
import rego4k.values.Value

/**
 * A branch of a rule for the type checker: the rule after OPA's rewrites and in OPA's order, its [path] in the data document
 * (for example `["a", "p"]` for `p[x]` in `package a`) and the [suffix] of its head ref (`[x]`). The path ends at the first
 * term of the head ref that is not a scalar.
 */
internal class TypedRule(val path: List<Value>, val suffix: List<Term>, val rule: Rule)

/**
 * The types of the rules of a policy (`CheckTypes` in OPA). The type checker examines the rules in the order of their
 * dependencies, so that a rule knows the types of the rules that it uses. A rule with an error has any type.
 *
 * [builtins] are the types of the builtins, by name. [subjects] gives the term that each var of the compiler stands for.
 */
internal class RuleTypes(builtins: Map<String, FunctionType>, private val subjects: Map<String, Term>) {
    val errors = mutableListOf<RegoException>()

    /**
     * The environment with the types of the rules. It wraps the environment with the types of the builtins, as in OPA.
     * Thus a ref into `data` that no rule has goes to the builtins, and there it has any type.
     */
    val env = TypeEnv(null, TypeChecker(subjects, equalsAsUnification = true)).also { builtinEnv ->
        builtins.forEach { (name, t) -> builtinEnv.tree.put(name.split('.').map(::Str), t) }
    }.wrap()

    /** Examines [rules] and puts their types into [env]. */
    fun check(rules: List<TypedRule>) {
        dependencyOrder(rules).forEach(::check)
    }

    /** Puts the [types] of the rules of a policy into [env], for the type check of a query. */
    fun put(types: Map<List<Value>, Type>) {
        types.forEach { (path, t) -> env.tree.put(listOf(Str("data")) + path, t) }
    }

    /** The types of the rules, by their paths in the data document. */
    fun types(): Map<List<Value>, Type> = leaves(env.tree.children[Str("data")], emptyList())

    private fun leaves(node: TypeTree?, path: List<Value>): Map<List<Value>, Type> = when {
        node == null -> emptyMap()
        node.isLeaf -> mapOf(path to node.type!!)
        else -> node.children.flatMap { (k, c) -> leaves(c, path + k).entries.map { it.toPair() } }.toMap()
    }

    private fun check(r: TypedRule) {
        val rule = r.rule
        val path = (listOf(Str("data")) + r.path).map(::Scalar)
        val body = (rule as? Rule.Defined)?.body ?: emptyList()
        val (bodyEnv, found) = env.checker.checkBody(env.wrap(), body)
        if (found.isNotEmpty()) {
            errors += found
            env.tree.put(path.map { it.value }, Type.ANY)
            return
        }
        val head = rule.head
        val t = when (rule.kind) {
            RuleKind.FUNCTION -> {
                head.args!!.forEach { arg -> argVars(arg).forEach { v -> if (bodyEnv.type(Var(v)) == null) bodyEnv.putVar(v, Type.ANY) } }
                FunctionType(head.args.map(bodyEnv::type), value(bodyEnv, head))
            }
            RuleKind.SINGLE -> nested(bodyEnv, r.suffix, value(bodyEnv, head))
            RuleKind.MULTI -> bodyEnv.type(head.key!!)?.let { nested(bodyEnv, r.suffix, SetType(it)) }
        }
        t?.let { env.tree.insert(path, it, env) }
    }

    /** The type of the value of a head. A head without a value has the value `true`. */
    private fun value(env: TypeEnv, head: Head): Type? = head.value?.let(env::type) ?: Type.BOOLEAN

    private fun argVars(t: Term): List<String> = when (t) {
        is Var -> listOf(t.name)
        is ArrayTerm -> t.items.flatMap(::argVars)
        is ObjectTerm -> t.entries.flatMap { argVars(it.second) }
        else -> emptyList()
    }

    /** An object for each term of the ref [suffix] after the ground part of a head: `p[x].y := 1` gives `object[string: object[...]]`. */
    private fun nested(env: TypeEnv, suffix: List<Term>, t: Type?): Type? {
        if (suffix.isEmpty()) return t
        val value = nested(env, suffix.drop(1), t) ?: return null
        val key = env.type(suffix[0]) ?: return null
        return ObjectType(emptyList(), key to value)
    }

    /** The type errors of a query. */
    fun checkQuery(query: Body): List<RegoException> = TypeChecker(subjects, equalsAsUnification = false).checkBody(env, query).second

    companion object {
        /** The rules in an order where a rule comes after the rules that it uses. A cycle stops at the rule where it starts. */
        private fun dependencyOrder(rules: List<TypedRule>): List<TypedRule> {
            val out = LinkedHashSet<TypedRule>()
            val visiting = HashSet<TypedRule>()
            fun visit(r: TypedRule) {
                if (r in out || !visiting.add(r)) return
                val refs = dataRefs(r.rule)
                rules.filter { other -> refs.any { ref -> isPrefix(ref, other.path) || isPrefix(other.path, ref) } }.forEach(::visit)
                out += r
            }
            rules.forEach(::visit)
            return out.toList()
        }

        private fun isPrefix(a: List<Value>, b: List<Value>) = a.size <= b.size && b.subList(0, a.size) == a

        /** The ground prefixes of the refs into `data` of [rule], without `data`. */
        private fun dataRefs(rule: Rule): List<List<Value>> {
            val out = mutableListOf<List<Value>>()
            rule.terms().forEach { t ->
                if (t is Ref && t.headVar?.name == "data") out += t.path.takeWhile { it is Scalar }.map { (it as Scalar).value }
                if (t is Call && t.op.headVar?.name == "data") out += t.op.path.map { (it as Scalar).value }
            }
            return out
        }
    }
}
