package rego4k.compiler.typecheck

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.compiler.typecheck.errors.TypeError
import rego4k.compiler.typecheck.errors.argError
import rego4k.compiler.typecheck.errors.errorLocation
import rego4k.compiler.typecheck.errors.matchError
import rego4k.compiler.typecheck.errors.params
import rego4k.compiler.typecheck.errors.undefinedFunction
import rego4k.errors.RegoException
import rego4k.types.AnyType
import rego4k.types.FunctionType
import rego4k.types.Type
import rego4k.types.isNil
import rego4k.types.keys
import rego4k.types.or
import rego4k.types.unifies
import rego4k.types.values
import rego4k.values.Str
import rego4k.values.Value
import java.util.IdentityHashMap
import rego4k.trampolines.checkpoint

/**
 * The type checker of bodies (`typeChecker` in `check.go` of OPA). It examines each expression of a body in order:
 * the refs, the closures, the calls of functions with the types of their arguments, and the unification of `=`.
 * A var gets the type of the first expression that binds it. As in OPA, the checker does not examine the body of `every`.
 * But it examines the comprehensions in the body of `every`, in the environment around `every` (`checkClosures` in OPA).
 *
 * [subjects] gives the term that each var of the compiler stands for, for the messages. If [equalsAsUnification] is true,
 * `a == b` is examined as `a = b`, as OPA does for the rules of a module. [dependents] gives the rules that a `with`
 * modifier can change.
 */
internal class TypeChecker(
    private val subjects: Map<String, Term>,
    private val equalsAsUnification: Boolean,
    private val dependents: Dependents,
) {

    /** Examines [body] in a new environment around [env]. Returns the environment with the types of the vars, and the errors. */
    suspend fun checkBody(env: TypeEnv, body: Body): Pair<TypeEnv, List<RegoException>> {
        checkpoint()
        val bodyEnv = TypeEnv(env, this)
        val errors = mutableListOf<RegoException>()
        body.forEach { e ->
            exprs(e).forEach { expr ->
                val exprEnv = if (expr.with.isEmpty()) bodyEnv else withEnv(bodyEnv, expr)
                val closureErrors = closures(exprEnv, expr)
                errors += closureErrors
                val refs = RefChecker(exprEnv, subjects).also { it.visit(expr) }.errors
                errors += refs
                checkExpr(exprEnv, expr)?.let { err ->
                    // An unknown type is probably the result of the error of a ref or a closure. Then that error is enough.
                    if (!((closureErrors.isNotEmpty() || refs.isNotEmpty()) && err.nilType)) errors += err.error
                }
            }
        }
        return bodyEnv to errors
    }

    /** The environment of a closure body, or null if the body has an error. A comprehension with an error has no type. */
    suspend fun closure(env: TypeEnv, body: Body): TypeEnv? = checkClosure(env, body).let { (e, errors) -> if (errors.isEmpty()) e else null }

    /** The last result of [checkClosure] for each closure body: the environment around the body, its version, and the result. */
    private val checkedClosures = IdentityHashMap<Body, Triple<TypeEnv, Long, Pair<TypeEnv, List<RegoException>>>>()

    /**
     * [checkBody] for the body of a closure. As OPA does, the checker examines a closure for [closures], and again for
     * each time it needs the type of the closure. If the environment did not change, the result is the same. Thus the
     * checker keeps the last result. Without it, the time grows exponentially with the depth of nested comprehensions.
     */
    private suspend fun checkClosure(env: TypeEnv, body: Body): Pair<TypeEnv, List<RegoException>> {
        val version = env.version()
        checkedClosures[body]?.let { (checkedEnv, checkedVersion, result) -> if (checkedEnv === env && checkedVersion == version) return result }
        return checkBody(env, body).also { checkedClosures[body] = Triple(env, version, it) }
    }

    /**
     * [e] and the expressions in its `not` and its blocks. As in OPA (`WalkExprs` that stops at each expression), the list
     * does not have the expressions of a comprehension or of the body of `every`. [closures] examines a comprehension in
     * an environment of its own, so its vars do not get a type here. OPA does not examine the calls and the unifications
     * of an operand of `and` or `or`, so the list does not have them either: `y == true or ...` does not give `y` a type.
     * But [RefChecker] and [closures] examine the refs and the comprehensions of the operands.
     * In OPA, `not x with ...` is one negated expression with the modifiers. Thus the inner expression of `not` gets the
     * modifiers of [e], and the checker examines it in their environment.
     */
    private fun exprs(e: Expr): List<Expr> = mutableListOf<Expr>().also { out ->
        // Deep-recursive, so 10000 nested `not { }` bodies do not overflow the stack.
        DeepRecursiveFunction<Expr, Unit> { x ->
            out += x
            when (val k = x.kind) {
                is Not -> callRecursive(if (k.expr.kind is Block) k.expr else k.expr.copy(with = x.with + k.expr.with))
                is Block -> k.body.forEach { callRecursive(it) }
                is TermExpr, is Every, is SomeIn, is SomeDecl, is Logic -> {}
            }
        }(e)
    }

    /**
     * The errors of the comprehensions of [e], also in the body of `every`. A comprehension with an error hides the
     * comprehensions in it.
     */
    private suspend fun closures(env: TypeEnv, e: Expr): List<RegoException> {
        val errors = mutableListOf<RegoException>()
        suspend fun term(t: Term) {
            checkpoint()
            val body = when (t) {
                is ArrayCompr -> t.body
                is SetCompr -> t.body
                is ObjectCompr -> t.body
                else -> null
            }
            if (body != null) {
                val found = checkClosure(env, body).second
                if (found.isNotEmpty()) { errors.clear(); errors += found; return }
            }
            when (t) {
                is Ref -> { term(t.head); t.path.forEach { term(it) } }
                is ArrayTerm -> t.items.forEach { term(it) }
                is SetTerm -> t.items.forEach { term(it) }
                is ObjectTerm -> t.entries.forEach { (k, v) -> term(k); term(v) }
                is Call -> t.args.forEach { term(it) }
                is ArrayCompr -> { term(t.head); t.body.forEach { b -> exprTerms(b).forEach { x -> term(x) } } }
                is SetCompr -> { term(t.head); t.body.forEach { b -> exprTerms(b).forEach { x -> term(x) } } }
                is ObjectCompr -> { term(t.key); term(t.value); t.body.forEach { b -> exprTerms(b).forEach { x -> term(x) } } }
                else -> {}
            }
        }
        exprTerms(e).forEach { term(it) }
        return errors
    }

    /**
     * The terms of [e] and of its nested expressions, without the bodies of comprehensions. It is deep-recursive and adds
     * the terms to one list, so a chain of 10000 `and` takes linear time and does not overflow the stack.
     */
    private fun exprTerms(e: Expr): List<Term> = mutableListOf<Term>().also { out ->
        DeepRecursiveFunction<Expr, Unit> { x ->
            when (val k = x.kind) {
                is TermExpr -> out += k.term
                is Not -> callRecursive(k.expr)
                is Every -> { out += listOfNotNull(k.key, k.value, k.domain); k.body.forEach { callRecursive(it) } }
                is Block -> k.body.forEach { callRecursive(it) }
                is Logic -> { callRecursive(k.left); callRecursive(k.right) }
                is SomeIn, is SomeDecl -> {}
            }
            x.with.forEach { out += it.value }
        }(e)
    }

    /**
     * The environment of an expression with `with` modifiers (`withEnv` in OPA). A replaced document gets the union of its
     * type and the type of the value. The rules that a modifier on `data` can change ([dependents]) have any type.
     * A replaced function keeps its type, so that [checkWith] can compare it with the value.
     */
    private suspend fun withEnv(env: TypeEnv, e: Expr): TypeEnv {
        var withEnv = env
        val targets = mutableListOf<Pair<List<Value>, Type>>()
        for (w in e.with) {
            val target = w.target
            val targetType = env.refType(target)
            val replacesFunction = targetType is FunctionType
            if (target.headVar?.name == "data") {
                val changed = dependents.of(target.path.map { (it as? Scalar)?.value }, replacesFunction)
                if (changed.isNotEmpty()) withEnv = withEnv.wrapWith().also { layer -> changed.forEach { layer.tree.put(listOf(DATA) + it, Type.ANY) } }
            }
            if (replacesFunction) continue
            val ground = target.path.takeWhile { it is Scalar }
            val t = if (ground.size == target.path.size && targetType != null) or(targetType, env.type(w.value)) ?: Type.ANY else Type.ANY
            targets += listOf(Str(target.headVar!!.name)) + ground.map { (it as Scalar).value } to t
        }
        if (targets.isEmpty()) return withEnv
        // The replaced documents come last, so that a document keeps the type of its value if another modifier changes a rule that it uses.
        return withEnv.wrapWith().also { layer -> targets.forEach { (path, t) -> layer.tree.put(path, t) } }
    }

    private suspend fun checkExpr(env: TypeEnv, e: Expr): TypeError? {
        checkWith(env, e)?.let { return it }
        val call = (e.kind as? TermExpr)?.term as? Call ?: return null
        return when (call.opName) {
            "eq", "assign" -> checkEq(env, e, call)
            "equal" -> if (equalsAsUnification && call.args.size == 2) checkEq(env, e, call) else checkBuiltin(env, e, call)
            "internal.member_2", "internal.member_3" -> checkMember(env, e, call) ?: checkBuiltin(env, e, call)
            "print" -> null
            else -> checkBuiltin(env, e, call)
        }
    }

    /** A replacement of a function with `with` must have the same number of arguments. */
    private suspend fun checkWith(env: TypeEnv, e: Expr): TypeError? = e.with.firstNotNullOfOrNull { w ->
        val target = env.refType(w.target) as? FunctionType ?: return@firstNotNullOfOrNull null
        val value = env.type(w.value) as? FunctionType ?: return@firstNotNullOfOrNull null
        if (unifies(target, value)) null else argError(e.errorLocation, refToName(w.target), "arity mismatch", value.args, params(target, withResult = false))
    }

    private suspend fun checkEq(env: TypeEnv, e: Expr, call: Call): TypeError? {
        val (a, b) = call.args
        val ta = env.type(a)
        val tb = env.type(b)
        return if (unify2(env, a, ta, b, tb)) null else matchError(e.errorLocation, ta, tb)
    }

    /** `x in xs` and `k, v in xs`: the element must be able to be in the collection. */
    private suspend fun checkMember(env: TypeEnv, e: Expr, call: Call): TypeError? {
        val withKey = call.opName == "internal.member_3"
        val arity = if (withKey) 3 else 2
        if (call.args.size < arity) return null
        val collection = env.type(call.args[arity - 1])
        val values = values(collection) ?: return null
        if (withKey) checkMemberOperand(env, e, call.args[0], keys(collection))?.let { return it }
        return checkMemberOperand(env, e, call.args[arity - 2], values)
    }

    private suspend fun checkMemberOperand(env: TypeEnv, e: Expr, term: Term, t: Type?): TypeError? {
        if (t == null || isNil(t)) return null
        val have = env.type(term)
        return if ((!isNil(have) && !unifies(have, t)) || !unify1(env, term, t, false)) matchError(e.errorLocation, have, t) else null
    }

    /** The ref of a function by its name: `io.jwt.decode` is the ref `io.jwt.decode`, also if the parser made one var of it. */
    private fun functionRef(name: String): Ref = name.split('.').let { parts -> Ref(Var(parts[0]), parts.drop(1).map { Scalar(rego4k.values.Str(it)) }) }

    private suspend fun checkBuiltin(env: TypeEnv, e: Expr, call: Call): TypeError? {
        val name = refToName(call.op)
        val t = env.refType(functionRef(name)) ?: return undefinedFunction(e.errorLocation, name)
        if (t is AnyType && t.of.isEmpty()) return null
        val f = t as? FunctionType ?: return undefinedFunction(e.errorLocation, name)
        val want = params(f, withResult = f.result != null)
        val args = call.args
        val pre = args.map { env.type(it) }
        if (args.size > want.size) return argError(e.errorLocation, name, "too many arguments", pre, want)
        if (args.size < f.args.size) return argError(e.errorLocation, name, "too few arguments", pre, want)
        args.forEachIndexed { i, arg ->
            if (pre[i] != null && !isNil(pre[i]) && !unifies(pre[i], want[i].type)) return argError(e.errorLocation, name, "invalid argument(s)", pre, want)
            if (!unify1(env, arg, want[i].type, false)) return argError(e.errorLocation, name, "invalid argument(s)", args.map { env.type(it) }, want)
        }
        return null
    }
}

private val DATA = Str("data")
