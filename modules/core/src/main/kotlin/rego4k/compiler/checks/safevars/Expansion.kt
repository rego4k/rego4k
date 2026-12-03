package rego4k.compiler.checks.safevars

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.ast.traversals.collectVars
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import rego4k.compiler.RuleMetadata
import rego4k.compiler.resolution.UniqueNames
import rego4k.compiler.TEMPLATE_STRING
import rego4k.compiler.uniqueKeys
import rego4k.compiler.isPrintCall
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile
import rego4k.compiler.checks.safevars.vars.safetyVars

/**
 * The rewrites that OPA does before its safety check, on a rule or a query as the parser gives it. The safety check
 * ([UnsafeVars]) examines the result, so that it finds the same unsafe vars as OPA:
 * - A name of a rule or an import ([globals]) becomes its ref, unless a local var has the name: `allow` becomes `data.p.allow`.
 *   [arity] gives the number of args of a function by its full name, or null if the name is not a function.
 * - A declared local var gets a unique name from its declaration on: `x := 1` becomes `x$e0 := 1`. The name of an error shows `x`.
 *   A use of `x` in a closure before the declaration is another var, as in OPA.
 * - `some x` goes away, and `some k, v in xs` becomes `v = xs[k]`.
 * - A call in a term becomes an expression with an output var: `x = count(xs)` becomes `count(xs, $e0); x = $e0`.
 * - A ref with a composite, a comprehension or a call as its head gets a var: `[1, 2][i]` becomes `$e0 = [1, 2]; $e0[i]`.
 * - The domain of `every` becomes a var.
 * - The value of a `with` modifier with a ref or a closure becomes a var: `with input as x.y` becomes `$e0 = x.y` before the expression.
 *   The name of a function stays, and a name of a builtin becomes its ref: `with f as count`. In a query, only the expressions
 *   at the top level do this. In a body of a query, `count` stays a var.
 * - A ref, a call or a comprehension in the head of a rule moves into the body: `p := x.y` becomes `p := $e0 if { $e0 = x.y }`.
 * - The head of a comprehension with a ref or a closure moves into the body of the comprehension.
 * - Each argument of `print` goes into a set comprehension: `print(x)` becomes `print({$e0 | $e0 = x})`.
 * - A template string becomes a call of `internal.template_string` (see [templateCall]), and then an expression.
 *
 * The new vars start with `$`, so that no error shows them. For `not expr`, the new expressions come before the negated expression,
 * as in OPA. An operand of `and` or `or` without braces that expands to more than one expression becomes a block.
 */
@Rego4kVolatile class Expansion(
    private val globals: Map<String, Ref>,
    private val names: UniqueNames,
    private val arity: (String) -> Int?,
    private val moves: Moves,
) {

    /** For each enclosing body, its local vars and their unique names. A body adds each declaration when it comes to it. */
    private val scopes = ArrayDeque<MutableMap<String, String>>()

    /** For each new var, the term that it stands for. An error shows the term in place of the var. */
    val subjects = HashMap<String, Term>()

    private fun fresh(subject: Term) = Var("\$e${names.next()}").also { subjects[it.name] = subject }

    private fun unique(name: String) = "$name\$e${names.next()}"

    /** The values of the calls of `rego.metadata.*` in the current rule. A query has none. */
    private var metadata: RuleMetadata? = null

    /**
     * The vars that stand for the values of `rego.metadata.chain` and `rego.metadata.rule` in the current rule, by the
     * name of the builtin, with the values. As in OPA, the body binds each var at its start.
     */
    private val metadataVars = HashMap<String, Pair<Var, Value>>()

    private fun metadataVar(name: String, value: Value): Term = metadataVars.getOrPut(name) { fresh(Scalar(value)) to value }.first

    /**
     * A branch of a rule with the terms of its head that OPA moves into the body. The head keeps the name of the rule.
     * A call of `rego.metadata.*` becomes the [metadata] of the rule (see [RuleMetadata.replace]).
     */
    fun rule(rule: Rule.Defined, metadata: RuleMetadata): Rule.Defined = Trampoline.run {
        this.metadata = metadata
        metadataVars.clear()
        val args = mutableSetOf<String>().also { s -> rule.head.args?.forEach { collectVars(it, s, includeClosures = false); rootRefHeads(it, s) } }
        // As in OPA, each arg gets a unique name. Thus an arg with the name of a builtin or a rule is a local var: `f(count) := count`.
        // `input` or `data` as the head of a ref in an arg is a local var too: `f(input.k)`.
        scopes.addLast(args.associateWithTo(mutableMapOf()) { unique(it) })
        val body = exprs(rule.body)
        val headExprs = mutableListOf<Expr>()
        val head = rule.head
        val location = rule.location
        suspend fun evaluated(t: Term) = term(t, location, headExprs).let { if (requiresEval(it)) hoist(it, location, headExprs) else it }
        val path = head.ref.path.map { t -> term(t, location, headExprs).let { if (it is Var || it is Scalar) it else hoist(it, location, headExprs) } }
        val expanded = head.copy(ref = Ref(head.ref.head, path), args = head.args?.map { term(it, location, headExprs) }, key = head.key?.let { evaluated(it) }, value = head.value?.let { evaluated(it) })
        scopes.removeLast()
        moves.detached += headExprs
        val metadataExprs = listOf("rego.metadata.chain", "rego.metadata.rule").mapNotNull { metadataVars[it] }
            .map { (v, value) -> eq(v, Scalar(value), location) }
        rule.copy(head = expanded, body = metadataExprs + body + headExprs, elseRule = null)
    }

    /** A query: a body at the top level, with the captures of OPA's `rego` package (see [rego4k.compiler.QueryCaptures]). */
    fun query(query: Body): Body {
        inQuery = true
        return Trampoline.run { body(query) }
    }

    /** True for a query. OPA moves the `with` values of a query into vars only at the top level, and those of a rule in each body. */
    private var inQuery = false

    /** Expands [body] in a new scope. */
    private suspend fun body(body: Body): Body {
        scopes.addLast(mutableMapOf())
        return exprs(body).also { scopes.removeLast() }
    }

    /**
     * Expands the expressions of a body in the current scope. Each declaration gives its vars unique names.
     * The left side of `x := ...` gets the new names after the right side and the `with` values, as in OPA.
     */
    private suspend fun exprs(body: Body): Body = body.flatMap { e ->
        val assign = ((e.kind as? TermExpr)?.term as? Call)?.takeIf { it.opName == "assign" }
        if (assign == null) {
            declarations(e).forEach { scopes.last()[it] = unique(it) }
            if (e.kind is SomeDecl) emptyList() else expr(e)
        } else {
            val exprs = expr(e)
            declarations(e).forEach { scopes.last()[it] = unique(it) }
            val last = exprs.last()
            val call = (last.kind as TermExpr).term as Call
            exprs.dropLast(1) + last.copy(kind = TermExpr(call.copy(args = listOf(renamed(assign.args[0]), call.args[1]))))
        }
    }

    /** The vars that [e] declares: `x := ...`, `some x` and `some x in xs`. */
    private fun declarations(e: Expr): Set<String> = when (val k = e.kind) {
        is SomeDecl -> k.vars.map { it.name }.toSet()
        is SomeIn -> mutableSetOf<String>().also { s -> listOfNotNull(k.key, k.value).forEach { patternVars(it, s) } } -
            mutableSetOf<String>().also { collectVars(k.collection, it, includeClosures = true) }
        is TermExpr -> (k.term as? Call)?.takeIf { it.opName == "assign" }?.let { mutableSetOf<String>().also { s -> patternVars(it.args[0], s) } }.orEmpty()
        else -> emptySet()
    }

    /** The names `input` and `data` where they are the head of a ref in [t], except in the keys of an object, as in OPA. */
    private fun rootRefHeads(t: Term, out: MutableSet<String>) {
        when (t) {
            is Ref -> { (t.head as? Var)?.name?.takeIf { it in UnsafeVars.RESERVED }?.let { out += it }; t.path.forEach { rootRefHeads(it, out) } }
            is ArrayTerm -> t.items.forEach { rootRefHeads(it, out) }
            is SetTerm -> t.items.forEach { rootRefHeads(it, out) }
            is ObjectTerm -> t.entries.forEach { rootRefHeads(it.second, out) }
            else -> {}
        }
    }

    /** The vars that a pattern binds:the vars outside the heads of refs, object keys and closures. */
    private fun patternVars(t: Term, out: MutableSet<String>) {
        when (t) {
            is Var -> if (!t.isWildcard) out += t.name
            is Ref -> t.path.forEach { patternVars(it, out) }
            is ArrayTerm -> t.items.forEach { patternVars(it, out) }
            is SetTerm -> t.items.forEach { patternVars(it, out) }
            is ObjectTerm -> t.entries.forEach { patternVars(it.second, out) }
            is Call -> t.args.forEach { patternVars(it, out) }
            else -> {}
        }
    }

    private suspend fun expr(source: Expr): List<Expr> {
        checkpoint()
        val e = if (source.isPrintCall) source.copy(with = emptyList()) else source
        val support = mutableListOf<Expr>()
        // OPA replaces the expression after it moves the calls of the `with` values into expressions of their own.
        metadata?.replace(e, ::metadataVar)?.let { replaced ->
            e.with.forEach { term(it.value, e.location, support) }
            hold(support)
            moves.moved += support
            return support + expr(replaced)
        }
        // As in OPA, the calls of all the `with` values move first (`expandExpr`), then the values (`rewriteWithModifiers`).
        val values = e.with.map { term(it.value, e.location, support) }
        val withs = e.with.zip(values) { w, value ->
            val rewritten = !inQuery || scopes.size == 1
            With(operator(w.target), when {
                !rewritten -> value
                value is Var && arity(value.name) != null -> Ref(value, emptyList())
                requiresEval(value) && !namesFunction(value) -> hoist(value, e.location, support)
                else -> value
            })
        }
        hold(support)
        val extras = mutableListOf<Expr>()
        val domainExprs = mutableListOf<Expr>()
        val kind = when (val k = e.kind) {
            is TermExpr -> when (val t = k.term) {
                is Call -> TermExpr(Call(operator(t.op), t.args.map { term(if (t.opName == "print") printArg(it, e.location) else it, e.location, extras) }, t.location))
                else -> TermExpr(term(t, e.location, extras))
            }
            is SomeIn -> {
                // As in OPA, a name of a rule in the pattern of `some` is not its ref.
                val value = inPattern { term(k.value, e.location, extras) }
                val key = k.key?.let { inPattern { term(it, e.location, extras) } } ?: Var("\$e${names.next()}")
                TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(value, ref(refHead(k.collection, e.location, extras), listOf(key), e.location, extras)), e.location))
            }
            is Every -> {
                val domain = fresh(k.domain)
                domainExprs += expr(eq(domain, k.domain, e.location).copy(with = withs)).map { it.copy(with = withs) }
                moves.detached += domainExprs
                val keyValue = mutableSetOf<String>().also { s -> listOfNotNull(k.key, k.value).forEach { patternVars(it, s) } }
                scopes.addLast(keyValue.associateWithTo(mutableMapOf()) { unique(it) })
                Every(k.key?.let { term(it, e.location, extras) }, term(k.value, e.location, extras), domain, exprs(k.body))
                    .also { scopes.removeLast() }
            }
            is Block -> Block(body(k.body))
            is Not -> when (val inner = k.expr.kind) {
                is Block -> Not(k.expr.copy(kind = Block(body(inner.body))))
                else -> expr(k.expr).let { exprs -> extras += exprs.dropLast(1); Not(exprs.last()) }
            }
            is Logic -> {
                suspend fun operand(op: Expr) = (op.kind as? Block)?.let { op.copy(kind = Block(body(it.body))) }
                    ?: expr(op).let { if (it.size == 1) it.single() else Expr(Block(it), location = op.location, generated = true) }
                when (k) {
                    is Logic.And -> Logic.And(operand(k.left), operand(k.right))
                    is Logic.Or -> Logic.Or(operand(k.left), operand(k.right))
                }
            }
            is SomeDecl -> k
        }
        val moved = support + domainExprs + extras.map { it.copy(with = withs) }
        moves.moved += moved
        return moved + e.copy(kind = kind, with = withs)
    }

    /** Adds the new vars of the expressions [moved] to [Moves.held]. Each new var starts with `$`. */
    private fun hold(moved: List<Expr>) = moved.forEach { e -> safetyVars(e).filterTo(moves.held) { it.startsWith('$') } }

    /** An argument of `print` in a set comprehension, as OPA does (`rewritePrintCalls`): `x` becomes `{$e0 | $e0 = x}`. */
    private fun printArg(arg: Term, location: Location?): Term = fresh(arg).let { SetCompr(it, listOf(eq(it, arg, location)), arg.location) }

    /** True while the expansion is in the pattern of `some ... in`. */
    private var pattern = false

    private inline fun <T> inPattern(f: () -> T): T {
        pattern = true
        return f().also { pattern = false }
    }

    /** A local var gets its unique name, and a global becomes its ref, except in a pattern of `some ... in`. */
    private fun name(v: Var): Term {
        scopes.reversed().firstNotNullOfOrNull { it[v.name] }?.let { return Var(it) }
        return globals[v.name]?.takeIf { !pattern } ?: v
    }

    /** The function that a call calls, or the target of a `with` modifier: a global name becomes its ref. */
    private fun operator(op: Ref): Ref = globals[op.headVar?.name]?.let { Ref(it.head, it.path + op.path) } ?: op

    /**
     * The term [t] without nested calls. The expressions that compute the calls go to [support]. The function does a
     * checkpoint of the [Trampoline], so a deep term, for example a chain of 10000 operators, does not overflow the stack.
     */
    private suspend fun term(t: Term, location: Location?, support: MutableList<Expr>): Term {
        checkpoint()
        return when (t) {
            is Var -> if (t.isWildcard) t else name(t)
            is Call -> {
                val replaced = metadata?.replace(t, ::metadataVar)
                if (replaced != null) term(replaced, location, support) else {
                    val call = Call(operator(t.op), t.args.map { term(it, location, support) }, t.location)
                    val out = fresh(call)
                    support += Expr(TermExpr(Call(call.op, call.args + out, call.location)), location = call.location ?: location)
                    out
                }
            }
            is Ref -> ref(refHead(t.head, location, support), t.path.map { term(it, location, support) }, location, support)
            is ArrayTerm -> ArrayTerm(t.items.map { term(it, location, support) })
            is SetTerm -> SetTerm(t.items.map { term(it, location, support) })
            is ObjectTerm -> ObjectTerm(uniqueKeys(t.entries) { renamed(it) }.map { (k, v) -> term(k, location, support) to term(v, location, support) })
            is ArrayCompr -> comprehension(listOf(t.head), t.body, location) { h, b -> t.copy(head = h[0], body = b) }
            is SetCompr -> comprehension(listOf(t.head), t.body, location) { h, b -> t.copy(head = h[0], body = b) }
            is ObjectCompr -> comprehension(listOf(t.key, t.value), t.body, location) { h, b -> t.copy(key = h[0], value = h[1], body = b) }
            is TemplateString -> term(templateCall(t), location, support)
            is Scalar -> t
        }
    }

    /**
     * The call that OPA makes of a template string (`rewriteTemplateStrings`): `internal.template_string` with an array
     * of the parts. A var becomes a set of the var. Each other part becomes a set comprehension: a closure. OPA makes
     * the set of a ref to rules that always give a value (see [rego4k.compiler.alwaysDefined]), but a ref without vars
     * gives the same errors in the two forms.
     *
     * ```rego
     * $"a{x}{y + 1}"      # internal.template_string(["a", {x}, {$e0 | $e0 = y + 1}])
     * ```
     */
    private fun templateCall(t: TemplateString): Call = Call(TEMPLATE_STRING, listOf(ArrayTerm(t.parts.map { part ->
        when (part) {
            is Var -> SetTerm(listOf(part))
            // OPA makes a new term of a call, without a location.
            is Term -> fresh(part).let { x -> SetCompr(x, listOf(eq(x, part, null)), if (part is Call) null else part.location) }
            is Expr -> (part.kind as TermExpr).term.let { term ->
                fresh(t).let { x -> SetCompr(x, listOf(eq(x, term, part.location).copy(with = part.with)), if (term is Call) null else term.location) }
            }
            else -> Scalar(Str(part as String))
        }
    })), null)

    /** An expression of a template string, with the new names of its vars and nothing else. */
    private suspend fun renamed(e: Expr): Expr = e.copy(
        kind = when (val k = e.kind) {
            is TermExpr -> TermExpr(renamed(k.term))
            is Not -> Not(renamed(k.expr))
            is Logic.And -> Logic.And(renamed(k.left), renamed(k.right))
            is Logic.Or -> Logic.Or(renamed(k.left), renamed(k.right))
            else -> k
        },
        with = e.with.map { With(it.target, renamed(it.value)) },
    )

    /** The term [t] with the new names of its vars. Its calls stay in it. The function does a checkpoint of the [Trampoline]. */
    private suspend fun renamed(t: Term): Term {
        checkpoint()
        return when (t) {
            is Var -> if (t.isWildcard) t else name(t)
            is Ref -> renamed(t.head).let { h -> if (h is Ref) Ref(h.head, h.path + t.path.map { renamed(it) }) else Ref(h, t.path.map { renamed(it) }) }
            is ArrayTerm -> ArrayTerm(t.items.map { renamed(it) })
            is SetTerm -> SetTerm(t.items.map { renamed(it) })
            is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> renamed(k) to renamed(v) })
            is Call -> Call(operator(t.op), t.args.map { renamed(it) }, t.location)
            is TemplateString -> TemplateString(t.parts.map { if (it is Term) renamed(it) else if (it is Expr) renamed(it) else it })
            is ArrayCompr, is SetCompr, is ObjectCompr -> term(t, null, mutableListOf())
            is Scalar -> t
        }
    }

    /** The ref of [path] in [head]. A composite or a closure as the head becomes a var, which [Moves.held] holds. */
    private fun ref(head: Term, path: List<Term>, location: Location?, support: MutableList<Expr>): Ref = when (head) {
        is Ref -> Ref(head.head, head.path + path)
        is ArrayTerm, is ObjectTerm, is SetTerm, is ArrayCompr, is SetCompr, is ObjectCompr ->
            Ref(hoist(head, location, support).also { moves.held += it.name }, path)
        else -> Ref(head, path)
    }

    /** The term [head] of a ref without nested calls (see [term]). The new vars of its calls go to [Moves.held]. */
    private suspend fun refHead(head: Term, location: Location?, support: MutableList<Expr>): Term {
        val start = support.size
        return term(head, location, support).also { hold(support.subList(start, support.size)) }
    }

    private suspend fun comprehension(head: List<Term>, body: Body, location: Location?, make: (List<Term>, Body) -> Term): Term {
        scopes.addLast(mutableMapOf())
        val b = exprs(body)
        val extra = mutableListOf<Expr>()
        val h = head.map { t -> term(t, location, extra).let { if (requiresEval(it)) hoist(it, location, extra) else it } }
        val all = b + extra
        scopes.removeLast()
        return make(h, all)
    }

    /** A new var, and the expression `var = t` in [support]. */
    private fun hoist(t: Term, location: Location?, support: MutableList<Expr>): Var = fresh(t).also { support += eq(it, t, location) }

    private fun eq(a: Term, b: Term, location: Location?) =
        Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(a, b), location)), location = location)

    /** The name of a function, for example `object.get` or `data.a.f`. */
    private fun namesFunction(t: Term) = t is Ref && t.head is Var && t.path.all { it is Scalar && it.value is Str } && arity(refToName(t)) != null

    /** OPA's `requiresEval`: the term has a ref or a closure. */
    private val requiresEval = DeepRecursiveFunction<Term, Boolean> { t ->
        when (t) {
            is Ref, is ArrayCompr, is SetCompr, is ObjectCompr -> true
            is ArrayTerm -> t.items.any { callRecursive(it) }
            is SetTerm -> t.items.any { callRecursive(it) }
            is ObjectTerm -> t.entries.any { callRecursive(it.first) || callRecursive(it.second) }
            is Call -> t.args.any { callRecursive(it) }
            is Var, is Scalar, is TemplateString -> false
        }
    }
}
