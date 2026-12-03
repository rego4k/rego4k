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
import rego4k.ast.traversals.walk
import rego4k.errors.RegoException
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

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
 *
 * The constructor is private, because one instance checks one rule. The companion makes it, and its members are
 * private.
 */
@Rego4kVolatile class LocalVars private constructor() {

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
                val current: Rule = branch
                val check = LocalVars().apply { Trampoline.run { checkRule(current) } }
                unused += check.unused
                val errors = check.argErrors + check.errors
                if (errors.isNotEmpty()) return errors
                branch = (branch as? Rule.Defined)?.elseRule
            }
            return emptyList()
        }

        /** The errors of the local vars of the query [body]. In a query, an unused declaration stops the compile too. */
        fun check(body: Body): List<RegoException> = LocalVars().run {
            Trampoline.run { checkBody(body, emptySet()) }
            errors + unused
        }
    }

    private suspend fun checkRule(rule: Rule) {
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

    /** Examines each comprehension of a term of the head, outside other comprehensions. Each comprehension has a check of its own. */
    private suspend fun headComprehensions(t: Term) {
        checkpoint()
        when (t) {
            is ArrayCompr, is SetCompr, is ObjectCompr -> {
                val check = LocalVars()
                with(check) { walk(t) }
                errors += check.errors
                unused += check.unused
            }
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
    private fun argCalls(t: Term) = walk(t) { part ->
        when (part) {
            is Call -> { argErrors += RegoException(RegoException.COMPILE, "rule arguments cannot contain calls", part.location); emptyList() }
            is Ref -> listOf(part.head) + part.path
            is ArrayTerm -> part.items
            is ObjectTerm -> part.entries.map { it.second }
            else -> emptyList()
        }
    }

    /**
     * The vars of a function parameter are args. A var that occurs two times in the parameters is one arg. As in OPA
     * (`rewriteLocalArgVars`), the vars of a ref are args too, also its head: `input` in `f(input.k)` is an arg.
     */
    private fun declareArgs(t: Term) = walk(t) { part ->
        when (part) {
            is Var -> {
                if (!part.isWildcard) lookup(part.name)?.let { it.used = true } ?: run { scopes.last()[part.name] = Name(Occurrence.ARG) }
                emptyList()
            }
            is Ref -> listOf(part.head) + part.path
            is ArrayTerm -> part.items
            is ObjectTerm -> part.entries.map { it.second }
            else -> emptyList()
        }
    }

    /** Examines [body] in the current scope. [used] are the vars of the head of the rule or comprehension. */
    private suspend fun checkBody(body: Body, used: Set<String>) {
        body.forEach { checkExpr(it) }
        checkUnusedDeclarations(body, used)
    }

    private suspend fun checkExpr(e: Expr) {
        checkpoint()
        val kind = e.kind
        when {
            kind is Not -> checkNot(e, kind)
            kind is TermExpr && isAssign(kind.term) -> checkAssignment(e, kind.term as Call)
            kind is SomeDecl -> kind.vars.forEach { declare(it.name, Occurrence.DECLARED, e.location) }
            kind is SomeIn -> checkSomeIn(e, kind)
            kind is Every -> checkEvery(e, kind)
            kind is Logic -> if (checkLogic(kind)) walk(e)
            kind is Block -> { nested(kind.body); walk(e) }
            else -> walk(e)
        }
    }

    private suspend fun checkAssignment(e: Expr, assign: Call) {
        walk(assign.args[1])
        e.with.forEach { walk(it.value) }
        declareAssigned(assign.args[0], assign.location ?: e.location)
    }

    /** Declares the vars on the left side of `:=`. A term that is not a var, an array or an object cannot be assigned. */
    private fun declareAssigned(t: Term, location: Location?) = walk(t) { part ->
        when (part) {
            is Var -> { if (!part.isWildcard) declare(part.name, Occurrence.ASSIGNED, location); emptyList() }
            is ArrayTerm -> part.items
            is ObjectTerm -> part.entries.map { it.second }
            else -> { errors += RegoException(RegoException.COMPILE, "cannot assign to ${part.typeName}", location); emptyList() }
        }
    }

    /**
     * `some k, v in xs` declares the vars of `k` and `v`, except the vars of `xs`.
     * A var of `k` or `v` that `xs` uses outside a closure is an error.
     */
    private suspend fun checkSomeIn(e: Expr, some: SomeIn) {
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

    private suspend fun checkEvery(e: Expr, every: Every) {
        walk(every.domain)
        scopes.addLast(HashMap())
        listOfNotNull(every.key, every.value).forEach { if (it is Var && !it.isWildcard) declare(it.name, Occurrence.DECLARED, e.location) }
        checkBody(every.body, emptySet())
        seenIn[every.body] = seenNames()
        e.with.forEach { walk(it.target); walk(it.value) }
        scopes.removeLast()
    }

    /** `not expr`. Only a `not { }` body can declare vars. */
    private suspend fun checkNot(e: Expr, not: Not) {
        val kind = not.expr.kind
        if (kind is Block) {
            scopes.addLast(HashMap())
            checkBody(kind.body, emptySet())
            seenIn[kind.body] = seenNames()
            e.with.forEach { walk(it.target); walk(it.value) }
            scopes.removeLast()
        } else if (checkImplicit(not.expr, NEGATED)) walk(e)
    }

    /**
     * The operands of `and` or `or`. Returns true if no operand assigns vars. Then the caller walks the expression, with
     * its operands. If not, the function walks each operand of `and` or `or` that has no such error. Thus a chain of
     * 10000 operators is walked one time, not one time for each operator.
     */
    private suspend fun checkLogic(logic: Logic): Boolean {
        checkpoint()
        val message = if (logic is Logic.And) "cannot assign vars inside implicit and operand" else "cannot assign vars inside implicit or operand"
        // The operands of `and` or `or` without an error. An error of such an operand does not stop the walk of this one.
        val walkable = mutableListOf<Expr>()
        val ok = listOf(logic.left, logic.right).map { operand ->
            when (val kind = operand.kind) {
                is Logic -> { if (checkLogic(kind)) walkable += operand; true }
                is Block -> { nested(kind.body); true }
                else -> checkImplicit(operand, message)
            }
        }
        if (ok.all { it }) return true
        walkable.forEach { walk(it) }
        return false
    }

    /** An operand of `not`, `and` or `or` without braces. It cannot assign vars. Returns false if it has an error. */
    private suspend fun checkImplicit(e: Expr, message: String): Boolean {
        val kind = e.kind
        when {
            kind is TermExpr && isAssign(kind.term) -> { errors += RegoException(RegoException.COMPILE, message, e.location); return false }
            kind is Not -> checkNot(e, kind)
            // The caller walks the expression. If an operand has an error, checkLogic walks the other operands.
            kind is Logic -> checkLogic(kind)
        }
        return true
    }

    /** Examines a block body in its own scope. Then the enclosing scope sees the vars that the block sees. */
    private suspend fun nested(body: Body) {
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
    private suspend fun walk(e: Expr) {
        checkpoint()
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

    private suspend fun nestedSeen(body: Body) = seenIn[body]?.forEach { see(it) } ?: body.forEach { walk(it) }

    /**
     * The walk of the terms. The check of the body of a comprehension is a part of the walk. The function does a
     * checkpoint of the [Trampoline], so a deep term, for example a chain of 10000 operators or 10000 nested
     * comprehensions, does not overflow the stack.
     */
    private suspend fun walk(t: Term) {
        checkpoint()
        when (t) {
            is Var -> if (!t.isWildcard) see(t.name)
            is Scalar -> {}
            is Ref -> { walk(t.head); t.path.forEach { walk(it) } }
            is ArrayTerm -> t.items.forEach { walk(it) }
            is SetTerm -> t.items.forEach { walk(it) }
            is ObjectTerm -> t.entries.forEach { (k, v) -> walk(k); walk(v) }
            is Call -> {
                val head = t.op.headVar?.name
                val declared = head?.let { lookup(it) }
                if (declared != null && declared.occurrence != Occurrence.SEEN)
                    errors += RegoException(RegoException.COMPILE, "called function ${refToName(t.op)} shadowed", t.location)
                walk(t.op)
                t.args.forEach { walk(it) }
            }
            is TemplateString -> t.parts.forEach { if (it is Term) walk(it); if (it is Expr) walk(it) }
            is ArrayCompr -> comprehension(t.body, listOf(t.head))
            is SetCompr -> comprehension(t.body, listOf(t.head))
            is ObjectCompr -> comprehension(t.body, listOf(t.key, t.value))
        }
    }

    private suspend fun comprehension(body: Body, head: List<Term>) {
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
    private fun boundVars(t: Term, out: MutableSet<String>) = walk(t) { part ->
        when (part) {
            is Var -> { if (!part.isWildcard) out += part.name; emptyList() }
            is Ref -> part.path
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.map { it.second }
            is Call -> part.args
            else -> emptyList()
        }
    }

    private fun isAssign(t: Term) = t is Call && t.opName == "assign" && t.args.size == 2
}

private const val NEGATED = "cannot assign vars inside negated expression"
