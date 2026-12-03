package rego4k.lsp.resolution

import org.eclipse.lsp4j.Range
import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.refToName
import rego4k.lsp.workspaces.SourceFile
import rego4k.values.Str
import java.util.Collections
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The [Occurrence]s of the names in the head and in the bodies of one rule: its body, its [moreBodies]
 * (`p if { a } { b }`), and its `else` branches. The walk visits the head one time, so each name of the head has one occurrence.
 *
 * The walk has two steps, because a var in a body can come before its declaration in a nested scope, for example
 * `[x | x := 1]`:
 * 1. Walk the rule. Make the [Scope]s, collect their declarations, and record each use of a var.
 * 2. Resolve each use: a local var of a scope, a global with a data path, or a builtin.
 */
@Rego4kVolatile class RuleOccurrences(
    private val file: SourceFile,
    private val globals: Globals,
    rule: Rule,
    moreBodies: List<Body>,
    private val path: List<String>,
) {
    /**
     * A var in the source, in its [scope]. [keys] are the keys of the ref that it is the head of. [call] is the ref that
     * names a function: the operator of a call, or the target of `with`. Such a ref is never a local var.
     */
    private class Use(val v: Var, val keys: List<Term>, val scope: Scope, val call: Ref?)

    private val uses = mutableListOf<Use>()
    private val declarations: MutableSet<Var> = Collections.newSetFromMap(IdentityHashMap())
    private val found = mutableListOf<Occurrence>()

    /** Each scope of the rule. */
    val scopes = mutableListOf<Scope>()

    /**
     * The walk of an expression in its scope. The walks of the expressions and of the terms are deep-recursive, so a deep
     * term, for example a chain of 20000 operators, does not overflow the stack. The two walks come before `init`,
     * because `init` uses them.
     */
    private val walkExpr: DeepRecursiveFunction<Pair<Expr, Scope>, Unit> = DeepRecursiveFunction { (e, scope) ->
        when (val kind = e.kind) {
            is TermExpr -> {
                val t = kind.term
                if (t is Call && t.opName == "assign") declare(t.args[0], scope)
                walkTerm.callRecursive(t to scope)
            }
            is SomeDecl -> kind.vars.forEach { declare(it, scope); walkTerm.callRecursive(it to scope) }
            is SomeIn -> {
                listOfNotNull(kind.key, kind.value).forEach { declare(it, scope) }
                listOfNotNull(kind.key, kind.value, kind.collection).forEach { walkTerm.callRecursive(it to scope) }
            }
            is Every -> {
                walkTerm.callRecursive(kind.domain to scope)
                val inner = nested(scope, e.location)
                listOfNotNull(kind.key, kind.value).forEach { declare(it, inner); walkTerm.callRecursive(it to inner) }
                kind.body.forEach { callRecursive(it to inner) }
            }
            is Block -> kind.body.forEach { callRecursive(it to scope) }
            is Not -> callRecursive(kind.expr to scope)
            is Logic -> { callRecursive(kind.left to scope); callRecursive(kind.right to scope) }
        }
        // A `with` target is `input`, a data path, a function or a builtin. It is never a local var.
        e.with.forEach { w ->
            val head = w.target.head
            if (head is Var) use(head, w.target.path, scope, w.target)
            walkTerm.callRecursive(w.value to scope)
        }
    }

    /** The walk of a term in its scope (see [walkExpr]). */
    private val walkTerm: DeepRecursiveFunction<Pair<Term, Scope>, Unit> = DeepRecursiveFunction { (t, scope) ->
        when (t) {
            is Var -> use(t, emptyList(), scope, null)
            is Scalar -> {}
            is Ref -> {
                val head = t.head
                if (head is Var) use(head, t.path, scope, null) else callRecursive(head to scope)
                t.path.forEach { callRecursive(it to scope) }
            }
            is Call -> {
                val head = t.op.head
                if (head is Var) use(head, t.op.path, scope, t.op) else callRecursive(head to scope)
                t.op.path.forEach { callRecursive(it to scope) }
                t.args.forEach { callRecursive(it to scope) }
            }
            is ArrayTerm -> t.items.forEach { callRecursive(it to scope) }
            is SetTerm -> t.items.forEach { callRecursive(it to scope) }
            is ObjectTerm -> t.entries.forEach { (k, v) -> callRecursive(k to scope); callRecursive(v to scope) }
            is ArrayCompr -> nested(scope, t.location).let { inner -> callRecursive(t.head to inner); t.body.forEach { walkExpr.callRecursive(it to inner) } }
            is SetCompr -> nested(scope, t.location).let { inner -> callRecursive(t.head to inner); t.body.forEach { walkExpr.callRecursive(it to inner) } }
            is ObjectCompr -> nested(scope, t.location).let { inner ->
                callRecursive(t.key to inner)
                callRecursive(t.value to inner)
                t.body.forEach { walkExpr.callRecursive(it to inner) }
            }
            is TemplateString -> t.parts.forEach { part ->
                if (part is Term) callRecursive(part to scope) else if (part is Expr) walkExpr.callRecursive(part to scope)
            }
        }
    }

    val occurrences: List<Occurrence>

    init {
        val ruleRange = file.range(rule.span!!)
        val args = scope(null, ruleRange)
        rule.head.args?.forEach { declare(it, args); term(it, args) }
        val headScope = scope(args, ruleRange)
        rule.head.ref.path.forEach { term(it, headScope) }
        listOfNotNull(rule.head.key, rule.head.value).forEach { term(it, headScope) }
        if (rule is Rule.Defined) {
            (listOf(rule.body) + moreBodies).forEach { body(it, scope(headScope, ruleRange, isRuleBody = true)) }
            generateSequence(rule.elseRule) { it.elseRule }.forEach { branch ->
                val branchScope = scope(args, ruleRange)
                branch.location?.let { found += Occurrence(file.uri, file.range(it), Target.DataPath(path), declaration = false) }
                branch.head.value?.let { term(it, branchScope) }
                body(branch.body, branchScope)
            }
        }
        uses.forEach(::resolve)
        // A local var without a declaration, for example a var that a unification binds, is declared where it first occurs.
        val firsts = found.filter { it.target is Target.LocalVar }.groupBy { it.target }.values
            .filter { list -> list.none { it.declaration } }
            .map { list -> list.minWith(compareBy({ it.range.start.line }, { it.range.start.character })) }
            .toSet()
        occurrences = found.map { if (it in firsts) it.copy(declaration = true) else it }
    }

    private fun scope(parent: Scope?, range: Range, isRuleBody: Boolean = false) = Scope(parent, range, isRuleBody).also { scopes += it }

    /** The scope of a comprehension or of `every` at [location] in [parent]. */
    private fun nested(parent: Scope, location: Location?) = scope(parent, location?.let(file::range) ?: parent.range)

    private fun body(body: Body, scope: Scope) = body.forEach { walkExpr(it to scope) }

    private fun term(t: Term, scope: Scope) = walkTerm(t to scope)

    /** Records [v]. The parser gives no location to the vars that it makes, for example the name of an operator such as `plus`. */
    private fun use(v: Var, keys: List<Term>, scope: Scope, call: Ref?) {
        if (v.location == null || v.isWildcard) return
        if (call == null) scope.occurring += v.name
        uses += Use(v, keys, scope, call)
    }

    /**
     * Declares each var of the pattern [t] in [scope], for example `x` and `y` in `[x, {"k": y}] := ...`. The function
     * uses a stack, not a recursion, so a deep pattern does not overflow the stack.
     */
    private fun declare(t: Term, scope: Scope) {
        val pending = ArrayDeque(listOf(t))
        while (pending.isNotEmpty()) {
            when (val next = pending.removeLast()) {
                is Var -> if (!next.isWildcard) { scope.declare(next.name); declarations += next }
                is ArrayTerm -> pending += next.items
                is ObjectTerm -> pending += next.entries.map { it.second }
                else -> {}
            }
        }
    }

    private fun resolve(use: Use) {
        val name = use.v.name
        if (use.call != null) {
            val path = globals.dataPath(name)
            val builtin = refToName(use.call).takeIf { it in globals.builtins }
            when {
                path != null -> dataPath(use.v, use.keys, path)
                builtin != null -> found += Occurrence(file.uri, file.range((use.call.location ?: use.v.location)!!), Target.BuiltinFunction(builtin), declaration = false)
            }
            return
        }
        val scope = use.scope.scopeOf(name, globals.isGlobal(name))
        if (scope != null) found += Occurrence(file.uri, file.range(use.v.location!!), scope.localVar(name), use.v in declarations)
        else globals.dataPath(name)?.let { dataPath(use.v, use.keys, it) }
    }

    /**
     * The occurrences of the global var [v] that refers to the data [path], and of each string key in [keys] after it.
     * If [v] is the name of an import, its occurrence has the import.
     */
    private fun dataPath(v: Var, keys: List<Term>, path: List<String>) {
        if (path.size > 1) found += Occurrence(file.uri, file.range(v.location!!), Target.DataPath(path), declaration = false, globals.import(v.name))
        var prefix = path
        for (key in keys) {
            val name = ((key as? Scalar)?.value as? Str)?.value ?: break
            prefix = prefix + name
            key.location?.let { found += Occurrence(file.uri, file.range(it), Target.DataPath(prefix), declaration = false) }
        }
    }
}
