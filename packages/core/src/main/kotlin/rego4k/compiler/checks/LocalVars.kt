package rego4k.compiler.checks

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
import rego4k.ast.terms.*
import rego4k.ast.traversals.collectVars
import rego4k.errors.RegoException
import java.util.IdentityHashMap

/**
 * Examines the declarations of local vars in one rule or query, as OPA does when it rewrites the local vars
 * (`rewriteLocalVars` in OPA's compiler). For example, it finds these errors:
 * - `x; x := 1`: "var x referenced above".
 * - `some x; x := 1`: "var x declared above".
 * - `some x` without a use of `x`: "declared var x unused".
 * - `not x := 1`: "cannot assign vars inside negated expression".
 * - `some x in x`: "var x assigned before".
 *
 * Each body has a scope. A comprehension, a `not { }` body, an `every` body and a block operand of `and` or `or`
 * have their own scopes. A var that a body uses, but that no scope declares, is "seen" in the scope of that body.
 * After the check of a block body, its seen vars are seen in the enclosing body too, as in OPA.
 */
internal class LocalVars private constructor() {

    private enum class Occurrence { SEEN, ASSIGNED, DECLARED, ARG }

    /** One name in a scope. [used] is true if an expression after the declaration refers to it. */
    private class Name(val occurrence: Occurrence) {
        var used = false
    }

    private val scopes = ArrayDeque<HashMap<String, Name>>().apply { addLast(HashMap()) }

    /** For each nested body that this check examined, the vars that it sees. A walk of the enclosing expression sees them again. */
    private val seenIn = IdentityHashMap<Body, Set<String>>()

    private val errors = mutableListOf<RegoException>()

    /** The calls in the parameters of a function. Unlike [errors], they do not stop the check of the body. */
    private val argErrors = mutableListOf<RegoException>()
    private val unused = mutableListOf<RegoException>()

    companion object {
        /**
         * The errors of the local vars of [rule] and its `else` branches. The check of the branches stops at the first branch with an error.
         * The errors for unused declarations go to [unused], because they do not stop the compile.
         */
        fun check(rule: Rule, unused: MutableList<RegoException>): List<RegoException> {
            var branch: Rule? = rule
            while (branch != null) {
                val check = LocalVars().apply { checkRule(branch) }
                unused += check.unused
                val errors = check.argErrors + check.errors
                if (errors.isNotEmpty()) return errors
                branch = (branch as? Rule.Defined)?.elseRule
            }
            return emptyList()
        }

        /** The errors of the local vars of the query [body]. In a query, an unused declaration stops the compile too. */
        fun check(body: Body): List<RegoException> = LocalVars().run {
            checkBody(body, emptySet())
            errors + unused
        }
    }

    private fun checkRule(rule: Rule) {
        val head = rule.head
        // A comprehension in the head has its own check, without the vars of the body.
        (head.ref.path + head.args.orEmpty() + listOfNotNull(head.key, head.value)).forEach { headComprehensions(it) }
        if (rule !is Rule.Defined) return
        head.args?.forEach { argCalls(it) }
        head.args?.forEach { declareArgs(it) }
        val used = mutableSetOf<String>()
        (head.ref.path + listOfNotNull(head.key, head.value)).forEach { collectVars(it, used, includeClosures = true) }
        checkBody(rule.body, used)
    }

    private fun headComprehensions(t: Term) {
        when (t) {
            is ArrayCompr, is SetCompr, is ObjectCompr -> LocalVars().also { it.walk(t) }.let { errors += it.errors; unused += it.unused }
            is ArrayTerm -> t.items.forEach { headComprehensions(it) }
            is SetTerm -> t.items.forEach { headComprehensions(it) }
            is ObjectTerm -> t.entries.forEach { (k, v) -> headComprehensions(k); headComprehensions(v) }
            else -> {}
        }
    }

    /**
     * A function parameter cannot have a call (`rewriteLocalArgVars` in OPA). As in OPA, the check examines the items of
     * arrays and refs and the values of objects. It does not examine the keys of objects, sets and comprehensions.
     */
    private fun argCalls(t: Term) {
        when (t) {
            is Call -> argErrors += RegoException(RegoException.COMPILE, "rule arguments cannot contain calls", t.location)
            is Ref -> (listOf(t.head) + t.path).forEach { argCalls(it) }
            is ArrayTerm -> t.items.forEach { argCalls(it) }
            is ObjectTerm -> t.entries.forEach { argCalls(it.second) }
            else -> {}
        }
    }

    /**
     * The vars of a function parameter are args. A var that occurs two times in the parameters is one arg. As in OPA
     * (`rewriteLocalArgVars`), the vars of a ref are args too, also its head: `input` in `f(input.k)` is an arg.
     */
    private fun declareArgs(t: Term) {
        when (t) {
            is Var -> if (!t.isWildcard) lookup(t.name)?.let { it.used = true } ?: run { scopes.last()[t.name] = Name(Occurrence.ARG) }
            is Ref -> (listOf(t.head) + t.path).forEach { declareArgs(it) }
            is ArrayTerm -> t.items.forEach { declareArgs(it) }
            is ObjectTerm -> t.entries.forEach { declareArgs(it.second) }
            else -> {}
        }
    }

    /** Examines [body] in the current scope. [used] are the vars of the head of the rule or comprehension. */
    private fun checkBody(body: Body, used: Set<String>) {
        body.forEach { checkExpr(it) }
        checkUnusedDeclarations(body, used)
    }

    private fun checkExpr(e: Expr) {
        val kind = e.kind
        when {
            kind is Not -> checkNot(e, kind)
            kind is TermExpr && isAssign(kind.term) -> checkAssignment(e, kind.term as Call)
            kind is SomeDecl -> kind.vars.forEach { declare(it.name, Occurrence.DECLARED, e.location) }
            kind is SomeIn -> checkSomeIn(e, kind)
            kind is Every -> checkEvery(e, kind)
            kind is Logic -> checkLogic(e, kind)
            kind is Block -> { nested(kind.body); walk(e) }
            else -> walk(e)
        }
    }

    private fun checkAssignment(e: Expr, assign: Call) {
        walk(assign.args[1])
        e.with.forEach { walk(it.value) }
        declareAssigned(assign.args[0], assign.location ?: e.location)
    }

    /** Declares the vars on the left side of `:=`. A term that is not a var, an array or an object cannot be assigned. */
    private fun declareAssigned(t: Term, location: Location?) {
        when (t) {
            is Var -> if (!t.isWildcard) declare(t.name, Occurrence.ASSIGNED, location)
            is ArrayTerm -> t.items.forEach { declareAssigned(it, location) }
            is ObjectTerm -> t.entries.forEach { declareAssigned(it.second, location) }
            else -> errors += RegoException(RegoException.COMPILE, "cannot assign to ${t.typeName}", location)
        }
    }

    /**
     * `some k, v in xs` declares the vars of `k` and `v`, except the vars of `xs`.
     * A var of `k` or `v` that `xs` uses outside a closure is an error.
     */
    private fun checkSomeIn(e: Expr, some: SomeIn) {
        val bound = sortedSetOf<String>()
        listOfNotNull(some.key, some.value).forEach { boundVars(it, bound) }
        val domain = mutableSetOf<String>().also { collectVars(some.collection, it, includeClosures = false) }
        val before = bound.filter { it in domain }
        if (before.isNotEmpty()) {
            before.forEach { errors += RegoException(RegoException.COMPILE, "var $it assigned before", e.location) }
            return
        }
        val inClosures = mutableSetOf<String>().also { collectVars(some.collection, it, includeClosures = true) }
        bound.filter { it !in inClosures }.forEach { declare(it, Occurrence.DECLARED, e.location) }
        walk(e)
    }

    private fun checkEvery(e: Expr, every: Every) {
        walk(every.domain)
        scopes.addLast(HashMap())
        listOfNotNull(every.key, every.value).forEach { if (it is Var && !it.isWildcard) declare(it.name, Occurrence.DECLARED, e.location) }
        checkBody(every.body, emptySet())
        seenIn[every.body] = seenNames()
        e.with.forEach { walk(it.target); walk(it.value) }
        scopes.removeLast()
    }

    /** `not expr`. Only a `not { }` body can declare vars. */
    private fun checkNot(e: Expr, not: Not) {
        val kind = not.expr.kind
        if (kind is Block) {
            scopes.addLast(HashMap())
            checkBody(kind.body, emptySet())
            seenIn[kind.body] = seenNames()
            e.with.forEach { walk(it.target); walk(it.value) }
            scopes.removeLast()
        } else if (checkImplicit(not.expr, NEGATED)) walk(e)
    }

    private fun checkLogic(e: Expr, logic: Logic) {
        val message = if (logic is Logic.And) "cannot assign vars inside implicit and operand" else "cannot assign vars inside implicit or operand"
        val ok = listOf(logic.left, logic.right).map { operand ->
            val kind = operand.kind
            if (kind is Block) { nested(kind.body); true } else checkImplicit(operand, message)
        }
        if (ok.all { it }) walk(e)
    }

    /** An operand of `not`, `and` or `or` without braces. It cannot assign vars. Returns false if it has an error. */
    private fun checkImplicit(e: Expr, message: String): Boolean {
        val kind = e.kind
        when {
            kind is TermExpr && isAssign(kind.term) -> { errors += RegoException(RegoException.COMPILE, message, e.location); return false }
            kind is Not -> checkNot(e, kind)
            kind is Logic -> checkLogic(e, kind)
        }
        return true
    }

    /** Examines a block body in its own scope. Then the enclosing scope sees the vars that the block sees. */
    private fun nested(body: Body) {
        scopes.addLast(HashMap())
        checkBody(body, emptySet())
        seenIn[body] = seenNames()
        scopes.removeLast()
    }

    private fun seenNames() = scopes.last().filterValues { it.occurrence == Occurrence.SEEN }.keys

    /** Declares [name] in the current scope. A name that the scope already has is an error. */
    private fun declare(name: String, occurrence: Occurrence, location: Location?) {
        val message = when (scopes.last()[name]?.occurrence) {
            null -> { scopes.last()[name] = Name(occurrence); return }
            Occurrence.SEEN -> "var $name referenced above"
            Occurrence.ASSIGNED -> "var $name assigned above"
            Occurrence.DECLARED -> "var $name declared above"
            Occurrence.ARG -> "arg $name redeclared"
        }
        errors += RegoException(RegoException.COMPILE, message, location)
    }

    private fun lookup(name: String): Name? = scopes.reversed().firstNotNullOfOrNull { it[name] }

    /** A use of [name]. If no scope has the name, the current scope sees it. */
    private fun see(name: String) {
        lookup(name)?.let { it.used = true } ?: run { scopes.last()[name] = Name(Occurrence.SEEN) }
    }

    /** The walk of all the terms of [e]: its kind and its `with` modifiers. A nested body that this check examined gives its seen vars. */
    private fun walk(e: Expr) {
        when (val k = e.kind) {
            is TermExpr -> walk(k.term)
            is SomeDecl -> {}
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach { walk(it) }
            is Every -> { walk(k.domain); nestedSeen(k.body) }
            is Block -> nestedSeen(k.body)
            is Logic -> { walk(k.left); walk(k.right) }
            is Not -> walk(k.expr)
        }
        e.with.forEach { walk(it.target); walk(it.value) }
    }

    private fun nestedSeen(body: Body) = seenIn[body]?.forEach { see(it) } ?: body.forEach { walk(it) }

    private fun walk(t: Term) = walkTerm(t)

    /** The walk of the terms. It is deep-recursive, so a deep term, for example a chain of 10000 operators, does not overflow the stack. */
    private val walkTerm = DeepRecursiveFunction<Term, Unit> { t ->
        when (t) {
            is Var -> if (!t.isWildcard) see(t.name)
            is Scalar -> {}
            is Ref -> { callRecursive(t.head); t.path.forEach { callRecursive(it) } }
            is ArrayTerm -> t.items.forEach { callRecursive(it) }
            is SetTerm -> t.items.forEach { callRecursive(it) }
            is ObjectTerm -> t.entries.forEach { (k, v) -> callRecursive(k); callRecursive(v) }
            is Call -> {
                val head = t.op.headVar?.name
                val declared = head?.let { lookup(it) }
                if (declared != null && declared.occurrence != Occurrence.SEEN)
                    errors += RegoException(RegoException.COMPILE, "called function ${refToName(t.op)} shadowed", t.location)
                callRecursive(t.op)
                t.args.forEach { callRecursive(it) }
            }
            is TemplateString -> t.parts.forEach { if (it is Term) callRecursive(it); if (it is Expr) walk(it) }
            is ArrayCompr -> comprehension(t.body, listOf(t.head))
            is SetCompr -> comprehension(t.body, listOf(t.head))
            is ObjectCompr -> comprehension(t.body, listOf(t.key, t.value))
        }
    }

    private fun comprehension(body: Body, head: List<Term>) {
        val used = mutableSetOf<String>().also { s -> head.forEach { collectVars(it, s, includeClosures = true) } }
        scopes.addLast(HashMap())
        checkBody(body, used)
        head.forEach { walk(it) }
        scopes.removeLast()
    }

    /**
     * Each var that the current scope declares with `some`, and that nothing uses, is an error. The check stops after the first error
     * of the rule or query, as in OPA. [used] are the vars of the head.
     */
    private fun checkUnusedDeclarations(body: Body, used: Set<String>) {
        if (errors.isNotEmpty() || unused.isNotEmpty()) return
        used.forEach { name -> lookup(name)?.used = true }
        scopes.last().filter { (name, n) -> n.occurrence == Occurrence.DECLARED && !n.used && name !in used }.keys.sorted().forEach { name ->
            val at = body.firstOrNull { name in declaredVars(it) } ?: body.firstOrNull()
            unused += RegoException(RegoException.COMPILE, "declared var $name unused", at?.location)
        }
    }

    private fun declaredVars(e: Expr): Set<String> = when (val k = e.kind) {
        is SomeDecl -> k.vars.map { it.name }.toSet()
        is SomeIn -> mutableSetOf<String>().also { s -> listOfNotNull(k.key, k.value).forEach { boundVars(it, s) } }
        else -> emptySet()
    }

    /** The vars that `some ... in` binds in a key or value: the vars outside the heads of refs, object keys and closures. */
    private fun boundVars(t: Term, out: MutableSet<String>) {
        when (t) {
            is Var -> if (!t.isWildcard) out += t.name
            is Ref -> t.path.forEach { boundVars(it, out) }
            is ArrayTerm -> t.items.forEach { boundVars(it, out) }
            is SetTerm -> t.items.forEach { boundVars(it, out) }
            is ObjectTerm -> t.entries.forEach { boundVars(it.second, out) }
            is Call -> t.args.forEach { boundVars(it, out) }
            else -> {}
        }
    }

    private fun isAssign(t: Term) = t is Call && t.opName == "assign" && t.args.size == 2
}

private const val NEGATED = "cannot assign vars inside negated expression"
