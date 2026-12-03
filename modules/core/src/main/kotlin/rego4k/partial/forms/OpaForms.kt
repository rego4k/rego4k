package rego4k.partial.forms

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.RuleKind
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.TemplateString
import rego4k.compiler.TEMPLATE_STRING
import rego4k.evaluator.rules.indexes.OpaRewrites
import rego4k.partial.terms.transform
import rego4k.partial.terms.arrayOf
import rego4k.partial.terms.objectOf
import rego4k.partial.terms.setOf
import rego4k.values.Bool
import rego4k.values.Str

/**
 * The names of the vars of OPA's compiler, for the bodies of one compile. OPA's compiler gives each var that it makes,
 * and each var that `:=` or `some` declares, the name `__localN__` in a module or `__localqN__` in a query. A wildcard
 * is `$N`. The compiler of rego4k keeps a declared var of a rule body or a query with its name, and gives the vars that
 * it makes a name with `$`. Thus the partial evaluator renames them, so that a residual query has OPA's vars, and the
 * vars of the query that are not OPA's generated vars stay in the result (see `copypropagation`). A new name is not
 * one of the [used] names of the source, as in OPA's `localVarGenerator`.
 */
class OpaNames(private val prefix: String, private val used: Set<String>) {
    private var next = 0

    /** The next name that the source does not use. */
    private fun next(): String = generateSequence { "$prefix${next++}__" }.first { it !in used }

    /** The renames of the vars of one rule and its `else` branches, or of one query. */
    inner class Renames(private val declared: Set<String>) {
        private val names = HashMap<String, String>()

        fun name(v: String): String = when {
            v == "input" || v == "data" -> v
            v.startsWith("\$_") && v.drop(2).all(Char::isDigit) -> "$" + v.drop(2)
            v.contains('$') || v in declared -> names.getOrPut(v) { next() }
            else -> v
        }

        /** A new var of the compiler, for example the key of `every` without a key. */
        fun fresh(): Var = Var(next())
    }

    /** The renames for a body whose top-level declarations are [body]'s `:=` and `some` vars. */
    fun renames(bodies: List<Body>): Renames = Renames(bodies.flatMap(::declared).toSet())

    /** The vars that the top level of [body] declares with `:=`, `some` or `some ... in`. */
    private fun declared(body: Body): List<String> = body.flatMap { e ->
        when (val k = e.kind) {
            is SomeDecl -> k.vars.map { it.name }
            is SomeIn -> listOfNotNull(k.key, k.value).flatMap(::varNames)
            is TermExpr -> (k.term as? Call)?.takeIf { it.opName == "assign" }?.let { varNames(it.args[0]) }.orEmpty()
            else -> emptyList()
        }
    }

    private fun varNames(t: Term): List<String> = when (t) {
        is Var -> listOf(t.name)
        is ArrayTerm -> t.items.flatMap(::varNames)
        is ObjectTerm -> t.entries.flatMap { varNames(it.second) }
        else -> emptyList()
    }
}

/**
 * The OPA form of a body of rego4k for the partial evaluator: OPA's rewrites (see [OpaRewrites]), the vars of OPA
 * (see [OpaNames]), `input` and `data` as refs, and a ground collection as a value. [arity] gives the number of args
 * of a function or a builtin.
 */
class OpaForm(private val rewrites: OpaRewrites, private val renames: OpaNames.Renames, private val arity: (String) -> Int?) {
    private companion object {
        /** The vars of the compiler of rego4k that hold a moved term: `MovedTerms`, `DynamicTerms`, `Expansion` and the domain of `every`. */
        val MOVED = Regex("""^\$(term|d|e|domain)\d+$""")
    }

    fun body(body: Body): Body = rewrites.body(templates(body)).map(::expr)

    /** [body] with each template string as OPA's call. A body without a template string stays the same body, for the rewrites. */
    private fun templates(body: Body): Body {
        var found = false
        transform(body) { t -> if (t is TemplateString) t.also { found = true } else null }
        return if (found) transform(body, ::templateCall) else body
    }

    /**
     * The call of OPA's compiler for the template string [t]: `internal.template_string` with an array of the texts and
     * the placeholders. A constant stays. Each other placeholder is a set: a set comprehension of the compiler (or its
     * moved var), or a set of one term. The
     * rewrites move the call into an expression of its own.
     */
    private fun templateCall(t: Term): Term? {
        if (t !is TemplateString || t.parts.any { it is Expr }) return null
        val parts = t.parts.map { part ->
            when (part) {
                is String -> Scalar(Str(part))
                is SetCompr, is SetTerm, is Scalar -> part
                is Var -> if (MOVED.matches(part.name)) part else SetTerm(listOf(part))
                else -> SetTerm(listOf(part as Term))
            }
        }
        return Call(TEMPLATE_STRING, listOf(ArrayTerm(parts)), t.location)
    }

    fun expr(e: Expr): Expr {
        val kind = when (val k = e.kind) {
            is TermExpr -> TermExpr(term(k.term))
            is Not -> Not(expr(k.expr))
            is Every -> Every(k.key?.let(::term) ?: renames.fresh(), term(k.value), term(k.domain), body(k.body))
            is Block -> Block(body(k.body))
            is Logic.And -> Logic.And(expr(k.left), expr(k.right))
            is Logic.Or -> Logic.Or(expr(k.left), expr(k.right))
            is SomeDecl, is SomeIn -> k
        }
        return e.copy(kind = kind, with = e.with.map { With(term(it.target) as Ref, withValue(it.value)) }, generated = e.generated || compilerMade(e))
    }

    /** The value of a `with` modifier: a function or a builtin that replaces a function is OPA's ref of the function. */
    private fun withValue(t: Term): Term {
        val name = (t as? Var)?.name ?: (t as? Ref)?.takeIf { it.path.isEmpty() }?.headVar?.name
        if (name != null && arity(name) != null) return operator(Ref(Var(name), emptyList()))
        return term(t)
    }

    /** The operator [op] as OPA's ref: `internal.member_2` is `internal["member_2"]`. */
    private fun operator(op: Ref): Ref {
        val head = op.head as? Var ?: return op
        if (!head.name.contains('.')) return op
        val parts = head.name.split('.')
        return Ref(Var(parts[0]), parts.drop(1).map { Scalar(Str(it)) } + op.path, op.location)
    }

    /**
     * True if the compiler of rego4k made [e], as OPA's compiler marks the expressions that it makes: a call whose output
     * is a var that the compiler made, or a unification that moves a term into a var (see [MOVED]).
     */
    private fun compilerMade(e: Expr): Boolean {
        val call = (e.kind as? TermExpr)?.term as? Call ?: return false
        if (call.opName == "eq") return MOVED.matches((call.args.firstOrNull() as? Var)?.name ?: "")
        if (call.args.size != (arity(call.opName) ?: return false) + 1) return false
        val output = call.args.last() as? Var ?: return false
        return output.name.startsWith("$") && !output.name.startsWith("\$_")
    }

    fun term(t: Term): Term = when (t) {
        is Var -> if (t.name == "input" || t.name == "data") Ref(t, emptyList(), t.location) else Var(renames.name(t.name), t.location)
        is Ref -> {
            val head = t.head
            Ref(if (head is Var) Var(renames.name(head.name), head.location) else term(head), t.path.map(::term), t.location)
        }
        is Call -> t.copy(op = operator(t.op), args = t.args.map(::term))
        is ArrayTerm -> arrayOf(t.items.map(::term))
        is SetTerm -> setOf(t.items.map(::term))
        is ObjectTerm -> objectOf(t.entries.map { (k, v) -> term(k) to term(v) })
        is ArrayCompr -> t.copy(head = term(t.head), body = body(t.body))
        is SetCompr -> t.copy(head = term(t.head), body = body(t.body))
        is ObjectCompr -> t.copy(key = term(t.key), value = term(t.value), body = body(t.body))
        else -> t
    }
}

/**
 * A rule in OPA's form. [ref] is the full ref of the head, from `data` (OPA's `Rule.Ref`). [pkg] is the ref of the
 * package of the rule. A rule `allow if ...` has the [value] `true`. A `contains` rule has a [key] and no value.
 * [elses] are the `else` branches of the rule, in order.
 */
class OpaRule(
    val ref: List<Term>,
    val pkg: List<Term>,
    val kind: RuleKind,
    val key: Term?,
    val value: Term?,
    val args: List<Term>?,
    val body: Body,
    val isDefault: Boolean,
    val elses: List<OpaRule>,
) {
    /** True if the ref of the head has no var (OPA's `Ref.IsGround`). */
    val groundRef: Boolean get() = ref.drop(1).all { it is Scalar }

    /** The term of the value of a `contains` rule or a rule with a value: the value, or else the key. */
    val valueOrKey: Term get() = value ?: key!!

    companion object {
        val TRUE = Scalar(Bool.TRUE)
    }
}
