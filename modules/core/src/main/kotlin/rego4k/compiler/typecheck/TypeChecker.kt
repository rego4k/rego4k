package rego4k.compiler.typecheck

import rego4k.ast.Body
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.terms.*
import rego4k.compiler.checks.RuleGraph
import rego4k.compiler.checks.RulePath
import rego4k.errors.RegoException
import rego4k.ast.traversals.exprs
import rego4k.optins.Rego4kVolatile
import rego4k.types.AnyType
import rego4k.types.ArrayType
import rego4k.types.FunctionArg
import rego4k.types.FunctionType
import rego4k.types.ObjectType
import rego4k.types.ScalarType
import rego4k.types.SetType
import rego4k.types.Type
import rego4k.values.Str
import rego4k.values.Value
import rego4k.trampolines.Trampoline
import rego4k.compiler.typecheck.environments.TypeEnv
import rego4k.compiler.typecheck.environments.TypeTree
import rego4k.compiler.typecheck.environments.isEmptyCollection

/**
 * The type checker of the compiler (`CheckTypes` in OPA). It examines the rules of a policy in the order of their
 * dependencies, and then each query against the types of the rules. The compiler gets it as a part (see `Compiler`),
 * so that a user can replace it or decorate it. `TypeChecker(builtins)` gives the type checker of OPA.
 *
 * In each function, [graph] holds the rules of the policy and the rules that each one uses: a `with` modifier on `data`
 * changes the types of the rules that use its target. [subjects] gives the term that each var of the compiler stands
 * for, for the messages.
 */
@Rego4kVolatile
interface TypeChecker {
    /** Examines the types of [rules], the rules of [graph] in the same order. */
    fun checkRules(rules: List<TypedRule>, graph: RuleGraph, subjects: Map<String, Term>): CheckedRules

    /** The type errors of [query]. [ruleTypes] are the types of the rules of the policy (see [CheckedRules.types]). */
    fun checkQuery(query: Body, ruleTypes: Map<List<Value>, Type>, graph: RuleGraph, subjects: Map<String, Term>): List<RegoException>

    companion object {
        /** The type checker of OPA, with the types of the [builtins] by name. */
        operator fun invoke(builtins: Map<String, FunctionType>): TypeChecker = RegoTypeChecker(builtins)
    }
}

/** The result of [TypeChecker.checkRules]: the [types] of the rules by their paths in the data document, and the [errors]. */
@Rego4kVolatile
class CheckedRules(val types: Map<List<Value>, Type>, val errors: List<RegoException>)

/**
 * The type checker of OPA (see [TypeChecker]), with the types of the [builtins] by name. Two of them are equal if their
 * builtins have the same [FunctionType.signature]s, because then they give the same results. The key of a cached
 * policy compares them.
 */
@Rego4kVolatile
class RegoTypeChecker(builtins: Map<String, FunctionType>) : TypeChecker {
    /** The tree of the [builtins]. It does not change, so all the type checks share it (see [RuleTypes]). */
    private val tree = builtinTypeTree(builtins)

    private val signatures = builtins.mapValues { it.value.signature }

    override fun checkRules(rules: List<TypedRule>, graph: RuleGraph, subjects: Map<String, Term>): CheckedRules {
        val types = RuleTypes(tree, subjects, graph)
        types.check(rules)
        return CheckedRules(types.types(), types.errors)
    }

    override fun checkQuery(query: Body, ruleTypes: Map<List<Value>, Type>, graph: RuleGraph, subjects: Map<String, Term>): List<RegoException> =
        RuleTypes(tree, subjects, graph).apply { put(ruleTypes) }.checkQuery(query)

    override fun equals(other: Any?) = this === other || other is RegoTypeChecker && signatures == other.signatures

    override fun hashCode() = signatures.hashCode()
}

/**
 * A branch of a rule for the type checker: the rule after OPA's rewrites and in OPA's order, its [path] in the data document
 * (for example `["a", "p"]` for `p[x]` in `package a`) and the [suffix] of its head ref (`[x]`). The path ends at the first
 * term of the head ref that is not a scalar.
 */
@Rego4kVolatile
class TypedRule(val path: List<Value>, val suffix: List<Term>, val rule: Rule)

/**
 * The tree of the [types] of the builtins, by the parts of their names. The type checker only reads it: each change goes
 * into an environment that wraps it. Thus all the compiles of a [rego4k.compiler.Compiler] share one tree.
 */
private fun builtinTypeTree(types: Map<String, FunctionType>): TypeTree =
    TypeTree().apply { types.forEach { (name, t) -> put(name.split('.').map(::Str), t) } }

/**
 * The types of the rules of a policy (`CheckTypes` in OPA). The type checker examines the rules in the order of their
 * dependencies, so that a rule knows the types of the rules that it uses. A rule with an error has any type.
 *
 * [builtins] is the tree of the types of the builtins (see [builtinTypeTree]). [subjects] gives the term that each var of the compiler stands for.
 * [graph] holds the rules and the rules that each one uses. It gives the rules that a `with` modifier can change (see [Dependents]).
 */
private class RuleTypes(builtins: TypeTree, private val subjects: Map<String, Term>, private val graph: RuleGraph) {
    private val dependents = Dependents(graph)

    val errors = mutableListOf<RegoException>()

    /**
     * The environment with the types of the rules. It wraps the environment with the types of the builtins, as in OPA.
     * Thus a ref into `data` that no rule has goes to the builtins, and there it has any type.
     */
    val env = TypeEnv(null, BodyChecker(subjects, equalsAsUnification = true, dependents)).also { it.tree = builtins }.wrap()

    /**
     * The rules that a `with` modifier of a rule replaces. Their values are not known, so the empty collections in their
     * types are any (`replacedRules` in OPA). For example, `default r := {}` is often replaced by a test.
     */
    private var replaced = emptySet<TypedRule>()

    /** Examines [rules], the rules of [graph] in the same order, and puts their types into [env]. */
    fun check(rules: List<TypedRule>) {
        val typed = graph.rules.zip(rules).toMap()
        val targets = rules.flatMap { r -> r.rule.exprs().flatMap { it.with }.map { it.target }.filter { it.headVar?.name == "data" } }
            .map { t -> t.path.map { (it as? Scalar)?.value } }
        replaced = targets.flatMap(graph::selectedBy).map(typed::getValue).toSet()
        dependencyOrder(graph).map(typed::getValue).forEach { Trampoline.run { check(it) } }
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

    private suspend fun check(r: TypedRule) {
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
                FunctionType(head.args.map { FunctionArg(bodyEnv.type(it)) }, FunctionArg(value(bodyEnv, head)))
            }
            RuleKind.SINGLE -> nested(bodyEnv, r.suffix, value(bodyEnv, head))
            RuleKind.MULTI -> bodyEnv.type(head.key!!)?.let { nested(bodyEnv, r.suffix, SetType(it)) }
        }
        t?.let { env.tree.insert(path, if (r in replaced) relaxEmptyCollections(it) else it, env) }
    }

    /** [t] with each empty collection type in it, at any depth, replaced by any (`relaxEmptyCollections` in OPA). */
    private fun relaxEmptyCollections(t: Type): Type = when {
        isEmptyCollection(t) -> Type.ANY
        t is ObjectType -> ObjectType(t.static.map { (k, v) -> k to v?.let(::relaxEmptyCollections) }, t.dynamic?.let { (k, v) -> k to v?.let(::relaxEmptyCollections) })
        t is ArrayType -> ArrayType(t.static.map { it?.let(::relaxEmptyCollections) }, t.dynamic?.let(::relaxEmptyCollections))
        t is SetType -> SetType(t.of?.let(::relaxEmptyCollections))
        t is AnyType -> AnyType.of(t.of.map(::relaxEmptyCollections))
        else -> t
    }

    /** The type of the value of a head. A head without a value has the value `true`. */
    private suspend fun value(env: TypeEnv, head: Head): Type? = head.value?.let { env.type(it) } ?: ScalarType.BOOLEAN

    /** The vars of the function parameter [t], also in the keys of an object and in a set (`WalkVars` in OPA). */
    private fun argVars(t: Term): List<String> = when (t) {
        is Var -> listOf(t.name)
        is ArrayTerm -> t.items.flatMap(::argVars)
        is SetTerm -> t.items.flatMap(::argVars)
        is ObjectTerm -> t.entries.flatMap { argVars(it.first) + argVars(it.second) }
        else -> emptyList()
    }

    /** An object for each term of the ref [suffix] after the ground part of a head: `p[x].y := 1` gives `object[string: object[...]]`. */
    private suspend fun nested(env: TypeEnv, suffix: List<Term>, t: Type?): Type? {
        if (suffix.isEmpty()) return t
        val value = nested(env, suffix.drop(1), t) ?: return null
        val key = env.type(suffix[0]) ?: return null
        return ObjectType(emptyList(), key to value)
    }

    /** The type errors of a query. */
    fun checkQuery(query: Body): List<RegoException> = Trampoline.run { BodyChecker(subjects, equalsAsUnification = false, dependents).checkBody(env, query).second }

    companion object {
        /**
         * The rules of [graph] in an order where a rule comes after the rules that it uses. A cycle stops at the rule where
         * it starts. The depth-first walk uses a loop with a stack, so a long chain of rules does not overflow the stack.
         */
        private fun dependencyOrder(graph: RuleGraph): List<RulePath> {
            val out = LinkedHashSet<RulePath>()
            val visited = HashSet<RulePath>()
            for (start in graph.rules) {
                if (!visited.add(start)) continue
                val stack = ArrayDeque(listOf(start to graph.uses(start).iterator()))
                while (stack.isNotEmpty()) {
                    val (rule, uses) = stack.last()
                    val next = uses.asSequence().firstOrNull { visited.add(it) }
                    if (next != null) stack.addLast(next to graph.uses(next).iterator()) else { stack.removeLast(); out += rule }
                }
            }
            return out.toList()
        }
    }
}
