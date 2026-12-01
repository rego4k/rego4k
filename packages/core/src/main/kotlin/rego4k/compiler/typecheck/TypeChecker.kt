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
    fun checkBody(env: TypeEnv, body: Body): Pair<TypeEnv, List<RegoException>> {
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
    fun closure(env: TypeEnv, body: Body): TypeEnv? = checkBody(env, body).let { (e, errors) -> if (errors.isEmpty()) e else null }

    /**
     * [e] and each expression in it, at any depth, also in comprehensions (OPA's `WalkExprs`), but not in the body of `every`.
     * In OPA, `not x with ...` is one negated expression with the modifiers. Thus the inner expression of `not` gets the
     * modifiers of [e], and the checker examines it in their environment.
     */
    private fun exprs(e: Expr): List<Expr> = listOf(e) + when (val k = e.kind) {
        is TermExpr -> termExprs(k.term)
        is Not -> exprs(if (k.expr.kind is Block) k.expr else k.expr.copy(with = e.with + k.expr.with))
        is Every -> termExprs(k.domain)
        is Block -> k.body.flatMap(::exprs)
        is Logic -> exprs(k.left) + exprs(k.right)
        is SomeIn, is SomeDecl -> emptyList()
    } + e.with.flatMap { termExprs(it.value) }

    private fun termExprs(t: Term): List<Expr> = when (t) {
        is Var, is Scalar, is TemplateString -> emptyList()
        is Ref -> termExprs(t.head) + t.path.flatMap(::termExprs)
        is ArrayTerm -> t.items.flatMap(::termExprs)
        is SetTerm -> t.items.flatMap(::termExprs)
        is ObjectTerm -> t.entries.flatMap { (k, v) -> termExprs(k) + termExprs(v) }
        is Call -> t.args.flatMap(::termExprs)
        is ArrayCompr -> termExprs(t.head) + t.body.flatMap(::exprs)
        is SetCompr -> termExprs(t.head) + t.body.flatMap(::exprs)
        is ObjectCompr -> termExprs(t.key) + termExprs(t.value) + t.body.flatMap(::exprs)
    }

    /**
     * The errors of the comprehensions of [e], also in the body of `every`. A comprehension with an error hides the
     * comprehensions in it.
     */
    private fun closures(env: TypeEnv, e: Expr): List<RegoException> {
        val errors = mutableListOf<RegoException>()
        fun term(t: Term) {
            val body = when (t) {
                is ArrayCompr -> t.body
                is SetCompr -> t.body
                is ObjectCompr -> t.body
                else -> null
            }
            if (body != null) {
                val found = checkBody(env, body).second
                if (found.isNotEmpty()) { errors.clear(); errors += found; return }
            }
            when (t) {
                is Ref -> { term(t.head); t.path.forEach(::term) }
                is ArrayTerm -> t.items.forEach(::term)
                is SetTerm -> t.items.forEach(::term)
                is ObjectTerm -> t.entries.forEach { (k, v) -> term(k); term(v) }
                is Call -> t.args.forEach(::term)
                is ArrayCompr -> { term(t.head); t.body.forEach { b -> exprTerms(b).forEach(::term) } }
                is SetCompr -> { term(t.head); t.body.forEach { b -> exprTerms(b).forEach(::term) } }
                is ObjectCompr -> { term(t.key); term(t.value); t.body.forEach { b -> exprTerms(b).forEach(::term) } }
                else -> {}
            }
        }
        exprTerms(e).forEach(::term)
        return errors
    }

    private fun exprTerms(e: Expr): List<Term> = when (val k = e.kind) {
        is TermExpr -> listOf(k.term)
        is Not -> exprTerms(k.expr)
        is Every -> listOfNotNull(k.key, k.value, k.domain) + k.body.flatMap(::exprTerms)
        is Block -> k.body.flatMap(::exprTerms)
        is Logic -> exprTerms(k.left) + exprTerms(k.right)
        is SomeIn, is SomeDecl -> emptyList()
    } + e.with.map { it.value }

    /**
     * The environment of an expression with `with` modifiers (`withEnv` in OPA). A replaced document gets the union of its
     * type and the type of the value. The rules that a modifier on `data` can change ([dependents]) have any type.
     * A replaced function keeps its type, so that [checkWith] can compare it with the value.
     */
    private fun withEnv(env: TypeEnv, e: Expr): TypeEnv {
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

    private fun checkExpr(env: TypeEnv, e: Expr): TypeError? {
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
    private fun checkWith(env: TypeEnv, e: Expr): TypeError? = e.with.firstNotNullOfOrNull { w ->
        val target = env.refType(w.target) as? FunctionType ?: return@firstNotNullOfOrNull null
        val value = env.type(w.value) as? FunctionType ?: return@firstNotNullOfOrNull null
        if (unifies(target, value)) null else argError(e.errorLocation, refToName(w.target), "arity mismatch", value.args, params(target, withResult = false))
    }

    private fun checkEq(env: TypeEnv, e: Expr, call: Call): TypeError? {
        val (a, b) = call.args
        val ta = env.type(a)
        val tb = env.type(b)
        return if (unify2(env, a, ta, b, tb)) null else matchError(e.errorLocation, ta, tb)
    }

    /** `x in xs` and `k, v in xs`: the element must be able to be in the collection. */
    private fun checkMember(env: TypeEnv, e: Expr, call: Call): TypeError? {
        val withKey = call.opName == "internal.member_3"
        val arity = if (withKey) 3 else 2
        if (call.args.size < arity) return null
        val collection = env.type(call.args[arity - 1])
        val values = values(collection) ?: return null
        if (withKey) checkMemberOperand(env, e, call.args[0], keys(collection))?.let { return it }
        return checkMemberOperand(env, e, call.args[arity - 2], values)
    }

    private fun checkMemberOperand(env: TypeEnv, e: Expr, term: Term, t: Type?): TypeError? {
        if (t == null || isNil(t)) return null
        val have = env.type(term)
        return if ((!isNil(have) && !unifies(have, t)) || !unify1(env, term, t, false)) matchError(e.errorLocation, have, t) else null
    }

    /** The ref of a function by its name: `io.jwt.decode` is the ref `io.jwt.decode`, also if the parser made one var of it. */
    private fun functionRef(name: String): Ref = name.split('.').let { parts -> Ref(Var(parts[0]), parts.drop(1).map { Scalar(rego4k.values.Str(it)) }) }

    private fun checkBuiltin(env: TypeEnv, e: Expr, call: Call): TypeError? {
        val name = refToName(call.op)
        val t = env.refType(functionRef(name)) ?: return undefinedFunction(e.errorLocation, name)
        if (t is AnyType && t.of.isEmpty()) return null
        val f = t as? FunctionType ?: return undefinedFunction(e.errorLocation, name)
        val want = params(f, withResult = f.result != null)
        val args = call.args
        val pre = args.map(env::type)
        if (args.size > want.size) return argError(e.errorLocation, name, "too many arguments", pre, want)
        if (args.size < f.args.size) return argError(e.errorLocation, name, "too few arguments", pre, want)
        args.forEachIndexed { i, arg ->
            if (pre[i] != null && !isNil(pre[i]) && !unifies(pre[i], want[i].type)) return argError(e.errorLocation, name, "invalid argument(s)", pre, want)
            if (!unify1(env, arg, want[i].type, false)) return argError(e.errorLocation, name, "invalid argument(s)", args.map(env::type), want)
        }
        return null
    }
}

private val DATA = Str("data")
