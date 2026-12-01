package rego4k.fuzz.generation

/**
 * The metamorphic transformations of a [Program]. Each transformation makes a related program. Most of them must
 * not change the result. But OPA is the oracle for each program, thus a transformation can also change the result.
 * A transformation returns null if it does not apply to the program.
 *
 * - `original`: no change.
 * - `reversed`: the query expressions in the opposite order. OPA rejects a var that the query uses before its `:=` or
 *   its `some`. Thus `=` replaces `:=`, and the `some` expressions stay first. The compiler must find the same order of evaluation.
 * - `swapped`: `a = b` becomes `b = a` in the query and in the rules.
 * - `withs-reversed`: the `with` modifiers of each expression in the opposite order. Modifiers on the same path
 *   must keep the last modifier, so this can change the result.
 * - `strict`: no change, but a builtin error stops the query. Then the engines must give the same error and message.
 * - `layout`: no change, but each rule and the query have line breaks inside their expressions (see `layout/Layout.kt`).
 *   OPA continues an expression across these line breaks, so the result must not change.
 * - `in-rule`: the query moves into the body of a rule `q` of the main package. The rule compiler and the query compiler must agree.
 */
val transformations: Map<String, (Program) -> Program?> = mapOf(
    "original" to { p -> p },
    "reversed" to { p ->
        if (p.query.size < 2) null
        else p.copy(query = p.query.filter { it is Expr.SomeIn } +
            p.query.filter { it !is Expr.SomeIn }.reversed().map { if (it is Expr.Assignment) Expr.Unification(it.left, it.right, it.withs) else it })
    },
    "swapped" to { p -> p.mapExprs { e -> if (e is Expr.Unification) e.copy(left = e.right, right = e.left) else e }.takeIf { it != p } },
    "withs-reversed" to { p -> p.mapExprs { it.withWiths(it.withs.reversed()) }.takeIf { it != p } },
    "strict" to { p -> p.copy(strict = true) },
    "layout" to { p -> p.copy(laidOut = true) },
    "in-rule" to { p ->
        val output = "[${p.queryVars.joinToString(", ")}]"
        val rule = Rule("q contains $output", p.query)
        val modules = if (p.modules.any { it.pkg == Program.PACKAGE }) p.modules.map { if (it.pkg == Program.PACKAGE) it.copy(rules = it.rules + rule) else it }
        else p.modules + Module(Program.PACKAGE, emptyList(), listOf(rule))
        p.copy(modules = modules, query = listOf(Expr.Unification(output, "data.${Program.PACKAGE}.q[_]")))
    },
)

private fun Program.mapExprs(f: (Expr) -> Expr) = copy(
    query = query.map(f),
    modules = modules.map { m -> m.copy(rules = m.rules.map { r -> r.copy(body = r.body?.map(f), elses = r.elses.map { e -> e.copy(body = e.body.map(f)) }) }) },
)
