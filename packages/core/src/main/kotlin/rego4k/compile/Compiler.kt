package rego4k.compile

import rego4k.Arr
import rego4k.Obj
import rego4k.RegoException
import rego4k.Str
import rego4k.Value
import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.ast.exprkind.*

/** A rule after compilation. The compiler resolves its names, renames its locals and reorders its bodies for safety. */
class CompiledRule(
    /** The ground path of the rule in the data tree, for example `["pkg", "p"]`. */
    val path: List<String>,
    /** The head-ref terms that follow the ground prefix, for example `[x]` for `p[x] := ...`. These terms can contain vars. */
    val suffix: List<Term>,
    val rule: Rule,
    /** For a [Rule.Defined], the rule and its `else` branches, in order. Each one is resolved separately. For a [Rule.Default], this list is empty. */
    val elseChain: List<Rule.Defined>,
) {
    val kind get() = rule.kind
    val isDefault get() = rule is Rule.Default
    val arity get() = rule.head.args?.size ?: 0
}

class RuleNode {
    val rules = mutableListOf<CompiledRule>()
    /** If true, a module declares this package. Thus the package exists in the data document, and its value can be `{}`. */
    var isPackage = false
    val children = linkedMapOf<String, RuleNode>()
    fun child(name: String) = children.getOrPut(name) { RuleNode() }
    val hasRules get() = rules.isNotEmpty()

    fun find(path: List<String>): RuleNode? = path.fold(this as RuleNode?) { n, s -> n?.children?.get(s) }
}

class CompiledPolicy(val root: RuleNode, val modules: List<Module>) {
    /** Returns the function rules by full name, for example `data.pkg.f`. */
    fun functionAt(path: List<String>): List<CompiledRule>? =
        root.find(path)?.rules?.filter { it.kind == RuleKind.FUNCTION }?.takeIf { it.isNotEmpty() }
}

class CompiledQuery(val body: Body, val resultVars: List<String>)

/**
 * Compiles parsed modules. [builtinArity] gives the declared arity of a builtin. If the builtin is unknown, it gives null.
 */
class Compiler(private val builtinArity: (String) -> Int?) {

    private var unique = 0

    fun compile(modules: List<Module>): CompiledPolicy {
        val root = RuleNode()
        val pkgGlobals = modules.groupBy { pkgPath(it.pkg) }.mapValues { (pkg, mods) ->
            mods.flatMap { it.rules }.map { (it.head.ref.head as Var).name }.toSet().associateWith { name ->
                Ref(Var("data"), (pkg + name).map { Scalar(Str(it)) })
            }
        }
        // Function arities. The compiler needs them to find the output args.
        val functionArity = mutableMapOf<String, Int>()
        modules.forEach { m ->
            m.rules.filter { it.head.args != null }.forEach { r ->
                val full = pkgPath(m.pkg) + headPath(r.head.ref).first
                functionArity["data." + full.joinToString(".")] = r.head.args!!.size
            }
        }
        val arity: (String) -> Int? = { name -> functionArity[name] ?: builtinArity(name) }

        // Annotations by scope, for `rego.metadata.chain()` and `rego.metadata.rule()`.
        val pkgAnn = HashMap<List<String>, Value>()
        val subPkgAnn = HashMap<List<String>, Value>()
        val docAnn = HashMap<List<String>, Value>()
        fun scopeOf(a: Value) = ((a as? Obj)?.get("scope") as? Str)?.value
        for (m in modules) {
            val pkg = pkgPath(m.pkg)
            m.annotations?.let { a -> if (scopeOf(a) == "subpackages") subPkgAnn.putIfAbsent(pkg, a) else pkgAnn.putIfAbsent(pkg, a) }
            for (r in m.rules) r.annotations?.let { a ->
                val path = pkg + headPath(r.head.ref).first
                when (scopeOf(a)) {
                    "document" -> docAnn.putIfAbsent(path, a)
                    "package" -> pkgAnn.putIfAbsent(pkg, a)
                    "subpackages" -> subPkgAnn.putIfAbsent(pkg, a)
                }
            }
        }
        fun pathValue(p: List<String>) = Arr(p.map { Str(it) })
        fun entry(p: List<String>, a: Value?) = Obj(listOfNotNull(Str("path") to pathValue(p), a?.let { Str("annotations") to it }))
        fun metadataFor(pkg: List<String>, rule: Rule): Pair<Value, Value> {
            val path = pkg + headPath(rule.head.ref).first
            val own = rule.annotations?.takeIf { scopeOf(it) == "rule" }
            val chain = mutableListOf<Value>(entry(path, own))
            docAnn[path]?.let { chain += entry(path, it) }
            pkgAnn[pkg]?.let { chain += entry(pkg, it) }
            for (n in pkg.size downTo 1) subPkgAnn[pkg.subList(0, n)]?.let { chain += entry(pkg.subList(0, n), it) }
            return Arr(chain) to (own ?: Obj.EMPTY)
        }

        for (module in modules) {
            val pkg = pkgPath(module.pkg)
            var pkgNode = root
            pkg.forEach { pkgNode = pkgNode.child(it) }
            pkgNode.isPackage = true
            val globals = HashMap(pkgGlobals[pkg]!!)
            module.imports.forEach { imp ->
                val head = (imp.path.head as Var).name
                if (head == "data" || head == "input") {
                    val alias = imp.alias ?: (imp.path.path.lastOrNull() as? Scalar)?.value?.let { (it as Str).value } ?: head
                    globals[alias] = imp.path
                }
            }
            for (rule in module.rules) {
                val resolver = Resolver(globals, arity, query = false, metadata = metadataFor(pkg, rule))
                val (resolved, chain) = when (rule) {
                    is Rule.Default -> resolver.resolveDefault(rule) to emptyList()
                    is Rule.Defined -> generateSequence(rule) { it.elseRule }.map { resolver.resolveDefined(it) }.toList().let { it.first() to it }
                }
                val (ground, suffix) = headPath(resolved.head.ref)
                val compiled = CompiledRule(ground, suffix, resolved, chain)
                var node = root
                compiled.path.forEach { node = node.child(it) }
                node.rules += compiled
            }
        }
        checkConflicts(root, emptyList())
        return CompiledPolicy(root, modules)
    }

    private fun checkConflicts(node: RuleNode, path: List<String>) {
        val kinds = node.rules.map { it.kind }.toSet()
        if (RuleKind.FUNCTION in kinds && kinds.size > 1)
            throw RegoException(RegoException.TYPE, "conflicting rules data.${path.joinToString(".")} found", node.rules.first().rule.location)
        val arities = node.rules.filter { it.kind == RuleKind.FUNCTION }.map { it.arity }.toSet()
        if (arities.size > 1)
            throw RegoException(RegoException.TYPE, "conflicting rules data.${path.joinToString(".")} found", node.rules.first().rule.location)
        node.children.forEach { (k, v) -> checkConflicts(v, path + k) }
    }

    fun compileQuery(body: Body): CompiledQuery {
        val resolver = Resolver(emptyMap(), builtinArity, query = true)
        val resolved = resolver.resolveQuery(body)
        val vars = linkedSetOf<String>()
        resolved.forEach { exprVars(it, vars) }
        return CompiledQuery(resolved, vars.filter { !it.contains("$") })
    }

    private fun pkgPath(ref: Ref): List<String> =
        listOf((ref.head as Var).name) + ref.path.map { ((it as Scalar).value as Str).value }

    /** Splits a head ref into its ground string prefix and the remaining terms. */
    private fun headPath(ref: Ref): Pair<List<String>, List<Term>> {
        val terms = if (ref.headVar?.name == "data") ref.path else listOf(Scalar(Str(ref.headVar!!.name))) + ref.path
        val ground = terms.takeWhile { it is Scalar && it.value is Str }.map { ((it as Scalar).value as Str).value }
        val start = if (ref.headVar?.name == "data") 0 else 0
        return ground to terms.drop(ground.size + start)
    }

    // ------------------------------------------------------------------ resolver

    private inner class Scope(val parent: Scope?) {
        val names = HashMap<String, String>()
        fun lookup(name: String): String? = names[name] ?: parent?.lookup(name)
    }

    private inner class Resolver(
        val globals: Map<String, Ref>,
        val arity: (String) -> Int?,
        val query: Boolean,
        /** Constant results for `rego.metadata.chain()` and `rego.metadata.rule()` in this rule. */
        val metadata: Pair<Value, Value>? = null,
    ) {
        /** Gives unique names to the locals of nested scopes and to declarations that shadow a name. Nested scopes are closures, `every` bodies and blocks. */
        fun fresh(name: String, scope: Scope): String =
            if (scope.parent != null || scope.lookup(name) != null) "$name\$${unique++}" else name

        fun declare(term: Term, scope: Scope): Term = when (term) {
            is Var -> if (term.isWildcard) term else Var(fresh(term.name, scope).also { scope.names[term.name] = it })
            is ArrayTerm -> ArrayTerm(term.items.map { declare(it, scope) })
            is ObjectTerm -> ObjectTerm(term.entries.map { (k, v) -> resolveTerm(k, scope) to declare(v, scope) })
            else -> resolveTerm(term, scope)
        }

        fun resolveQuery(body: Body): Body = reorder(resolveBody(body, Scope(null)), emptySet())

        fun resolveDefault(rule: Rule.Default): Rule.Default {
            val scope = Scope(null)
            val args = rule.head.args?.map { declareArg(it, scope) }
            return rule.copy(head = resolveHead(rule.head, args, scope))
        }

        /** Resolves one branch of a rule. Its `else` branches are resolved separately, so the result has no `else` branches. */
        fun resolveDefined(rule0: Rule.Defined): Rule.Defined {
            val rule = liftArgs(rule0)
            val scope = Scope(null)
            val args = rule.head.args?.map { declareArg(it, scope) }
            val body = resolveBody(rule.body, scope)
            val head = resolveHead(rule.head, args, scope)
            val bound = mutableSetOf<String>()
            args?.forEach { collectVars(it, bound, false) }
            return rule.copy(head = head, body = reorder(body, bound), elseRule = null)
        }

        private fun resolveHead(head: Head, args: List<Term>?, scope: Scope) = head.copy(
            ref = resolveHeadRef(head.ref, scope),
            args = args,
            key = head.key?.let { resolveTerm(it, scope) },
            value = head.value?.let { resolveTerm(it, scope) },
        )

        private fun isPattern(t: Term): Boolean = when (t) {
            is Var, is Scalar -> true
            is ArrayTerm -> t.items.all { isPattern(it) }
            is ObjectTerm -> t.entries.all { (k, v) -> k is Scalar && isPattern(v) }
            else -> false
        }

        /** `f($"{x}") := 1 if { x = "a" }` becomes `f($arg0) := 1 if { x = "a"; $arg0 = $"{x}" }`. */
        private fun liftArgs(rule: Rule.Defined): Rule.Defined {
            val args = rule.head.args ?: return rule
            if (args.all { isPattern(it) }) return rule
            val extra = mutableListOf<Expr>()
            val newArgs = args.map { a ->
                if (isPattern(a)) a else {
                    val v = Var("\$arg${unique++}")
                    extra += Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, a), rule.location)), location = rule.location)
                    v
                }
            }
            return rule.copy(head = rule.head.copy(args = newArgs), body = rule.body + extra)
        }

        private fun declareArg(t: Term, scope: Scope): Term = when (t) {
            is Var -> if (t.isWildcard) t else Var(t.name).also { scope.names[t.name] = t.name }
            is ArrayTerm -> ArrayTerm(t.items.map { declareArg(it, scope) })
            is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> resolveTerm(k, scope) to declareArg(v, scope) })
            else -> resolveTerm(t, scope)
        }

        private fun resolveHeadRef(ref: Ref, scope: Scope): Ref {
            val head = ref.headVar!!.name
            val base = globals[head] ?: Ref(Var("data"), emptyList()) // This case does not occur for packages.
            return Ref(base.head, base.path + ref.path.map { resolveTerm(it, scope) })
        }

        fun resolveBody(body: Body, scope: Scope): Body {
            // Register the vars that this body uses directly before the closures, so that nested closures share them.
            val direct = linkedSetOf<String>()
            val declared = mutableSetOf<String>()
            body.forEach { e ->
                when (val k = e.kind) {
                    is SomeDecl -> k.vars.forEach { declared += it.name }
                    is SomeIn -> { k.key?.let { collectVars(it, declared, false) }; collectVars(k.value, declared, false) }
                    is TermExpr -> {
                        val t = k.term
                        if (t is Call && t.opName == "assign") collectVars(t.args[0], declared, false)
                    }
                    else -> {}
                }
                collectExprVars(e, direct)
            }
            direct.removeAll(declared)
            direct.filter { it !in globals && scope.lookup(it) == null && !it.startsWith("$") && it != "input" && it != "data" }
                .forEach { scope.names[it] = if (scope.parent != null) "$it\$${unique++}" else it }
            return body.map { resolveExpr(it, scope) }
        }

        private fun collectExprVars(e: Expr, out: MutableSet<String>) {
            when (val k = e.kind) {
                is TermExpr -> collectVars(k.term, out, false)
                is SomeDecl -> {}
                is SomeIn -> { k.key?.let { collectVars(it, out, false) }; collectVars(k.value, out, false); collectVars(k.collection, out, false) }
                is Every -> collectVars(k.domain, out, false)
                is Block, is Logic -> {}
            }
            e.with.forEach { collectVars(it.value, out, false) }
        }

        fun resolveExpr(e: Expr, scope: Scope): Expr {
            val withs = e.with.map { With(resolveWithTarget(it.target), resolveTerm(it.value, scope)) }
            val kind = when (val k = e.kind) {
                is SomeDecl -> SomeDecl(k.vars.map { declare(it, scope) as Var })
                is Block -> Block(resolveGroup(k.body, scope))
                is Logic -> {
                    val left = resolveGroup(listOf(k.left), scope).single()
                    val right = resolveGroup(listOf(k.right), scope).single()
                    when (k) { is Logic.And -> Logic.And(left, right); is Logic.Or -> Logic.Or(left, right) }
                }
                is SomeIn -> {
                    val coll = resolveTerm(k.collection, scope)
                    SomeIn(k.key?.let { declare(it, scope) }, declare(k.value, scope), coll)
                }
                is Every -> {
                    val domain = resolveTerm(k.domain, scope)
                    val everyScope = Scope(scope)
                    val key = k.key?.let { declare(it, everyScope) }
                    val value = declare(k.value, everyScope)
                    val bodyScope = Scope(everyScope)
                    val body = resolveBody(k.body, bodyScope)
                    val bound = mutableSetOf<String>()
                    key?.let { collectVars(it, bound, false) }
                    collectVars(value, bound, false)
                    Every(key, value, domain, reorderNested(body, bound))
                }
                is TermExpr -> {
                    val t = k.term
                    if (t is Call && t.opName == "assign") {
                        val rhs = resolveTerm(t.args[1], scope)
                        val lhs = declare(t.args[0], scope)
                        TermExpr(Call(t.op, listOf(lhs, rhs), t.location))
                    } else TermExpr(resolveTerm(t, scope))
                }
            }
            return e.copy(kind = kind, with = withs)
        }

        private fun resolveWithTarget(target: Ref): Ref {
            val head = target.headVar ?: return target
            if (head.name == "input" || head.name == "data") return target
            globals[head.name]?.let { return Ref(it.head, it.path + target.path) }
            return target
        }

        fun resolveTerm(t: Term, scope: Scope): Term = when (t) {
            is Scalar -> t
            is Var -> resolveVar(t, scope)
            is Ref -> {
                val head = when (val h = t.head) {
                    is Var -> resolveVar(h, scope)
                    else -> resolveTerm(h, scope)
                }
                val path = t.path.map { resolveTerm(it, scope) }
                if (head is Ref) Ref(head.head, head.path + path) else Ref(head, path)
            }
            is ArrayTerm -> ArrayTerm(t.items.map { resolveTerm(it, scope) })
            is SetTerm -> SetTerm(t.items.map { resolveTerm(it, scope) })
            is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> resolveTerm(k, scope) to resolveTerm(v, scope) })
            is ArrayCompr -> closure(scope) { s -> val b = resolveBody(t.body, s); ArrayCompr(resolveTerm(t.head, s), b) }
            is SetCompr -> closure(scope) { s -> val b = resolveBody(t.body, s); SetCompr(resolveTerm(t.head, s), b) }
            is ObjectCompr -> closure(scope) { s -> val b = resolveBody(t.body, s); ObjectCompr(resolveTerm(t.key, s), resolveTerm(t.value, s), b) }
            is Call -> when {
                metadata != null && t.args.isEmpty() && t.opName == "rego.metadata.chain" -> Scalar(metadata.first)
                metadata != null && t.args.isEmpty() && t.opName == "rego.metadata.rule" -> Scalar(metadata.second)
                else -> Call(resolveOp(t.op, t), t.args.map { resolveTerm(it, scope) }, t.location)
            }
            is TemplateString -> TemplateString(t.parts.map {
                when (it) {
                    is Term -> resolveTerm(it, scope)
                    is Expr -> resolveExpr(it, scope)
                    else -> it
                }
            })
        }

        private fun <T : Term> closure(scope: Scope, f: (Scope) -> T): Term {
            val inner = Scope(scope)
            val t = f(inner)
            val outerBound = mutableSetOf<String>()
            // When the evaluator evaluates the closure, the vars that it can see in the outer scope are bound.
            fun allNames(s: Scope?): Set<String> = if (s == null) emptySet() else s.names.values.toSet() + allNames(s.parent)
            outerBound += allNames(scope)
            return when (t) {
                is ArrayCompr -> t.copy(body = reorderNested(t.body, outerBound))
                is SetCompr -> t.copy(body = reorderNested(t.body, outerBound))
                is ObjectCompr -> t.copy(body = reorderNested(t.body, outerBound))
                else -> t
            }
        }

        private fun resolveVar(v: Var, scope: Scope): Term {
            if (v.isWildcard) return v
            scope.lookup(v.name)?.let { return Var(it) }
            globals[v.name]?.let { return it }
            return v
        }

        private fun resolveOp(op: Ref, call: Call): Ref {
            val head = op.headVar!!.name
            if (head == "data") return op
            globals[head]?.let { return Ref(it.head, it.path + op.path) }
            val name = refToName(op)
            if (name == "eq" || name == "assign" || arity(name) != null) return op
            throw RegoException(RegoException.TYPE, "undefined function $name", call.location)
        }

        /** A block or logic operand. It has its own scope. The evaluator evaluates it when its outer vars are bound. */
        private fun resolveGroup(body: Body, scope: Scope): Body {
            val inner = Scope(scope)
            val resolved = resolveBody(body, inner)
            fun allNames(s: Scope?): Set<String> = if (s == null) emptySet() else s.names.values.toSet() + allNames(s.parent)
            return reorderNested(resolved, allNames(scope))
        }

        // The compiler reorders closures on the assumption that the outer vars are bound. The evaluator examines their safety again at eval time.
        private fun reorderNested(body: Body, outerBound: Set<String>): Body = reorder(body, outerBound, strict = false)

        // ---------------------------------------------------------------- safety

        /** The vars that the body uses directly, outside closures, while the compiler reorders the body. A closure that refers to these vars must wait. */
        private var bodyLocals: Set<String> = emptySet()

        fun reorder(body: Body, initiallyBound: Set<String>, strict: Boolean = true): Body {
            val saved = bodyLocals
            bodyLocals = mutableSetOf<String>().also { s -> body.forEach { exprVars(it, s) } }
            try { return reorder0(body, initiallyBound, strict) } finally { bodyLocals = saved }
        }

        private fun reorder0(body: Body, initiallyBound: Set<String>, strict: Boolean): Body {
            val bound = initiallyBound.toMutableSet()
            val remaining = body.toMutableList()
            val out = mutableListOf<Expr>()
            // If more than one expression refers to a var, the var needs an order. Other vars are local to their expression.
            val usage = HashMap<String, Int>()
            body.forEach { e -> mutableSetOf<String>().also { collectExprAllVars(e, it) }.forEach { usage.merge(it, 1, Int::plus) } }
            while (remaining.isNotEmpty()) {
                val idx = remaining.indexOfFirst { safeOutputs(it, bound, usage) != null }
                if (idx < 0) {
                    if (!strict) { out += remaining; break }
                    val unsafe = mutableSetOf<String>()
                    remaining.forEach { collectExprAllVars(it, unsafe) }
                    unsafe.removeAll(bound)
                    val name = unsafe.filter { !it.startsWith("$") }.minOrNull() ?: unsafe.minOrNull() ?: "?"
                    throw RegoException(RegoException.UNSAFE_VAR, "var ${name.substringBefore('$')} is unsafe", remaining.first().location)
                }
                val e = remaining.removeAt(idx)
                bound += safeOutputs(e, bound, usage)!!
                out += e
            }
            return out
        }

        /** If [e] can be evaluated with the [bound] vars, returns the vars that [e] binds. If not, returns null. */
        private fun safeOutputs(e: Expr, bound: Set<String>, usage: Map<String, Int>): Set<String>? {
            for (w in e.with) if (!evaluable(w.value, bound) && !namesFunction(w.value)) return null
            if (e.negated || e.kind is Block || e.kind is Logic) {
                val vs = mutableSetOf<String>()
                collectExprAllVars(e, vs)
                return if (vs.all { it in bound || (usage[it] ?: 0) <= 1 }) emptySet() else null
            }
            return when (val k = e.kind) {
                is SomeDecl, is Block, is Logic -> emptySet()
                is SomeIn -> {
                    if (!evaluable(k.collection, bound)) return null
                    val b = bound + refOutputs(k.collection, bound)
                    val out = mutableSetOf<String>()
                    k.key?.let { unifyOutputs(it, b, out) ?: return null }
                    unifyOutputs(k.value, b, out) ?: return null
                    refOutputs(k.collection, bound) + out
                }
                is Every -> {
                    if (!evaluable(k.domain, bound)) return null
                    val free = mutableSetOf<String>()
                    k.body.forEach { collectExprAllVars(it, free) }
                    if (free.any { it !in bound && (usage[it] ?: 0) > 1 }) return null
                    refOutputs(k.domain, bound)
                }
                is TermExpr -> termOutputs(k.term, bound)
            }
        }

        private fun collectExprAllVars(e: Expr, out: MutableSet<String>) {
            when (val k = e.kind) {
                is TermExpr -> collectVars(k.term, out, true)
                is SomeDecl -> {}
                is SomeIn -> { k.key?.let { collectVars(it, out, true) }; collectVars(k.value, out, true); collectVars(k.collection, out, true) }
                is Every -> { collectVars(k.domain, out, true); k.body.forEach { collectExprAllVars(it, out) } }
                is Block -> k.body.forEach { collectExprAllVars(it, out) }
                is Logic -> { collectExprAllVars(k.left, out); collectExprAllVars(k.right, out) }
            }
            e.with.forEach { collectVars(it.value, out, true) }
        }

        private fun termOutputs(t: Term, bound: Set<String>): Set<String>? {
            if (t is Call) {
                val name = refToName(t.op)
                if (name == "eq" || name == "assign") {
                    val out = mutableSetOf<String>()
                    return if (unifySafe(t.args[0], t.args[1], bound, out)) out else null
                }
                val n = arity(name)
                if (n != null && t.args.size == n + 1) {
                    val inputs = t.args.dropLast(1)
                    if (!inputs.all { evaluable(it, bound) }) return null
                    val b = bound + inputs.flatMap { refOutputs(it, bound) }
                    val out = mutableSetOf<String>()
                    unifyOutputs(t.args.last(), b, out) ?: return null
                    return (b - bound) + out
                }
            }
            if (!evaluable(t, bound)) return null
            return refOutputs(t, bound)
        }

        /** Unifies [a] and [b]. This succeeds if at least one side is evaluable and the other side is a pattern. It also succeeds element by element. */
        private fun unifySafe(a: Term, b: Term, bound: Set<String>, out: MutableSet<String>): Boolean {
            val cur = bound + out
            if (evaluable(a, cur)) {
                val b1 = cur + refOutputs(a, cur)
                if (evaluable(b, b1)) { out += refOutputs(a, cur); out += refOutputs(b, b1); return true }
                val o = mutableSetOf<String>()
                if (unifyOutputs(b, b1, o) != null) { out += refOutputs(a, cur); out += o; return true }
            }
            if (evaluable(b, cur)) {
                val b1 = cur + refOutputs(b, cur)
                val o = mutableSetOf<String>()
                if (unifyOutputs(a, b1, o) != null) { out += refOutputs(b, cur); out += o; return true }
            }
            if (a is ArrayTerm && b is ArrayTerm && a.items.size == b.items.size) {
                val pending = a.items.zip(b.items).toMutableList()
                while (pending.isNotEmpty()) {
                    val i = pending.indexOfFirst { (x, y) -> val tmp = mutableSetOf<String>(); unifySafe(x, y, bound + out, tmp) }
                    if (i < 0) return false
                    val (x, y) = pending.removeAt(i)
                    unifySafe(x, y, bound + out, out)
                }
                return true
            }
            if (a is ObjectTerm && b is ObjectTerm && a.entries.size == b.entries.size) {
                val bm = b.entries.toMap()
                val pairs = a.entries.map { (k, v) -> v to (bm[k] ?: return false) }
                return unifySafe(ArrayTerm(pairs.map { it.first }), ArrayTerm(pairs.map { it.second }), bound + out, out)
            }
            return false
        }

        /** If [t] can bind as a pattern against a value, adds the vars that it binds. */
        private fun unifyOutputs(t: Term, bound: Set<String>, out: MutableSet<String>): Unit? {
            when (t) {
                is Var -> if (t.name !in bound) out += t.name
                is Scalar -> {}
                is ArrayTerm -> t.items.forEach { unifyOutputs(it, bound, out) ?: return null }
                is ObjectTerm -> t.entries.forEach { (k, v) ->
                    if (!evaluable(k, bound)) return null
                    unifyOutputs(v, bound, out) ?: return null
                }
                else -> { if (!evaluable(t, bound + out)) return null; out += refOutputs(t, bound + out) }
            }
            return Unit
        }

        /** Returns the vars in ref paths that are not bound yet. When the evaluator evaluates the ref, it enumerates these vars. */
        private fun refOutputs(t: Term, bound: Set<String>): Set<String> {
            val out = mutableSetOf<String>()
            fun walk(t: Term) {
                when (t) {
                    is Ref -> {
                        walk(t.head)
                        t.path.forEach { p ->
                            when (p) {
                                is Var -> if (p.name !in bound) out += p.name
                                is ArrayTerm, is ObjectTerm -> unifyOutputs(p, bound, out)
                                else -> walk(p)
                            }
                        }
                    }
                    is ArrayTerm -> t.items.forEach(::walk)
                    is SetTerm -> t.items.forEach(::walk)
                    is ObjectTerm -> t.entries.forEach { walk(it.first); walk(it.second) }
                    is Call -> t.args.forEach(::walk)
                    is TemplateString -> {}
                    else -> {}
                }
            }
            walk(t)
            return out
        }

        /** Returns true if [t] can be evaluated to a value when the [bound] vars are bound. The vars in ref paths can be unbound. */
        fun evaluable(t: Term, bound: Set<String>): Boolean = when (t) {
            is Scalar -> true
            is Var -> t.name in bound || t.name == "input" || t.name == "data"
            is Ref -> {
                val headOk = when (val h = t.head) {
                    is Var -> h.name in bound || h.name == "input" || h.name == "data"
                    else -> evaluable(h, bound)
                }
                headOk && run {
                    val b = bound.toMutableSet()
                    t.path.all { p ->
                        when (p) {
                            is Var -> { b += p.name; true }
                            is ArrayTerm, is ObjectTerm -> unifyOutputs(p, b, b) != null
                            else -> evaluable(p, b).also { b += refOutputs(p, b) }
                        }
                    }
                }
            }
            is ArrayTerm -> evaluableAll(t.items, bound)
            is SetTerm -> evaluableAll(t.items, bound)
            is ObjectTerm -> evaluableAll(t.entries.flatMap { listOf(it.first, it.second) }, bound)
            is ArrayCompr, is SetCompr, is ObjectCompr -> closureFreeVars(t).all { it in bound || !isOuter(it) }
            is Call -> evaluableAll(t.args, bound)
            is TemplateString -> t.parts.all {
                when (it) {
                    is Term -> evaluable(it, bound)
                    is Expr -> (it.kind as TermExpr).term.let { x -> evaluable(x, bound) } && it.with.all { w -> evaluable(w.value, bound) }
                    else -> true
                }
            }
        }

        /** For `with f as g`: returns true if [t] names a builtin or a user function. */
        private fun namesFunction(t: Term): Boolean = when {
            t is Var -> arity(t.name) != null
            t is Ref && t.head is Var && t.path.all { it is Scalar && it.value is Str } -> arity(refToName(t)) != null
            else -> false
        }

        /** The evaluator evaluates sibling terms in the order that binds ref vars first. See `Evaluator.evalList`. */
        private fun evaluableAll(items: List<Term>, bound: Set<String>): Boolean {
            var b = bound
            while (true) {
                val nb = b + items.flatMap { refOutputs(it, b) }
                if (nb.size == b.size) break
                b = nb
            }
            return items.all { evaluable(it, b) }
        }

        // If a closure var is not bound outside the closure, it is local to the closure.
        private fun isOuter(name: String) = name in bodyLocals

        private fun closureFreeVars(t: Term): Set<String> = mutableSetOf<String>().also { collectVars(t, it, true) }
    }

    companion object {
        fun collectVars(t: Term, out: MutableSet<String>, includeClosures: Boolean) {
            when (t) {
                is Var -> if (t.name != "input" && t.name != "data") out += t.name
                is Scalar -> {}
                is Ref -> { collectVars(t.head, out, includeClosures); t.path.forEach { collectVars(it, out, includeClosures) } }
                is ArrayTerm -> t.items.forEach { collectVars(it, out, includeClosures) }
                is SetTerm -> t.items.forEach { collectVars(it, out, includeClosures) }
                is ObjectTerm -> t.entries.forEach { collectVars(it.first, out, includeClosures); collectVars(it.second, out, includeClosures) }
                is Call -> t.args.forEach { collectVars(it, out, includeClosures) }
                is TemplateString -> t.parts.forEach {
                    if (it is Term) collectVars(it, out, includeClosures)
                    if (it is Expr) { collectVars((it.kind as TermExpr).term, out, includeClosures); it.with.forEach { w -> collectVars(w.value, out, includeClosures) } }
                }
                is ArrayCompr -> if (includeClosures) { collectVars(t.head, out, true); t.body.forEach { collectExpr(it, out) } }
                is SetCompr -> if (includeClosures) { collectVars(t.head, out, true); t.body.forEach { collectExpr(it, out) } }
                is ObjectCompr -> if (includeClosures) { collectVars(t.key, out, true); collectVars(t.value, out, true); t.body.forEach { collectExpr(it, out) } }
            }
        }

        /** Collects the vars of an expression. It does not go into closures or `every` bodies. */
        fun exprVars(e: Expr, out: MutableSet<String>) {
            when (val k = e.kind) {
                is TermExpr -> collectVars(k.term, out, false)
                is SomeDecl -> k.vars.forEach { out += it.name }
                is SomeIn -> { k.key?.let { collectVars(it, out, false) }; collectVars(k.value, out, false); collectVars(k.collection, out, false) }
                is Every -> collectVars(k.domain, out, false)
                is Block, is Logic -> {}
            }
            e.with.forEach { collectVars(it.value, out, false) }
        }

        private fun collectExpr(e: Expr, out: MutableSet<String>) {
            when (val k = e.kind) {
                is TermExpr -> collectVars(k.term, out, true)
                is SomeDecl -> k.vars.forEach { out += it.name }
                is SomeIn -> { k.key?.let { collectVars(it, out, true) }; collectVars(k.value, out, true); collectVars(k.collection, out, true) }
                is Every -> { k.key?.let { collectVars(it, out, true) }; collectVars(k.value, out, true); collectVars(k.domain, out, true); k.body.forEach { collectExpr(it, out) } }
                is Block -> k.body.forEach { collectExpr(it, out) }
                is Logic -> { collectExpr(k.left, out); collectExpr(k.right, out) }
            }
            e.with.forEach { collectVars(it.value, out, true) }
        }
    }
}
