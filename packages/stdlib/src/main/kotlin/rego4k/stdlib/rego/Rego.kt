package rego4k.stdlib.rego

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.parser.grammar.RegoParser

/** `rego.parse_module` returns the parsed module as OPA AST JSON. This object also has the query-level fallbacks for `rego.metadata.*`. */
internal object Rego {
    private fun t(type: String, value: Value? = null): Obj =
        Obj(listOfNotNull(Str("type") to Str(type), value?.let { Str("value") to it }))

    fun term(x: Term): Value = when (x) {
        is Scalar -> when (val v = x.value) {
            is Null -> t("null")
            is Bool -> t("boolean", v)
            is Num -> t("number", v)
            is Str -> t("string", v)
            else -> t("unknown")
        }
        is Var -> t("var", Str(x.name))
        is Ref -> t("ref", Arr(listOf(term(x.head)) + x.path.map { term(it) }))
        is ArrayTerm -> t("array", Arr(x.items.map { term(it) }))
        is SetTerm -> t("set", Arr(x.items.map { term(it) }))
        is ObjectTerm -> t("object", Arr(x.entries.map { Arr(listOf(term(it.first), term(it.second))) }))
        is ArrayCompr -> t("arraycomprehension", Obj.of("term" to term(x.head), "body" to body(x.body)))
        is SetCompr -> t("setcomprehension", Obj.of("term" to term(x.head), "body" to body(x.body)))
        is ObjectCompr -> t("objectcomprehension", Obj.of("key" to term(x.key), "value" to term(x.value), "body" to body(x.body)))
        is Call -> t("call", Arr(listOf(term(x.op)) + x.args.map { term(it) }))
        is TemplateString -> t("templatestring", Arr(x.parts.map { if (it is Term) term(it) else Str(it.toString()) }))
    }

    private fun expr(e: Expr, i: Int): Value {
        val terms: Value = when (val k = e.kind) {
            is TermExpr -> (k.term as? Call)?.let { c -> Arr(listOf(term(c.op)) + c.args.map { term(it) }) } ?: term(k.term)
            is SomeDecl -> t("some", Arr(k.vars.map { term(it) }))
            is SomeIn -> t("some", Arr(listOfNotNull(k.key?.let { term(it) }, term(k.value), term(k.collection))))
            is Every -> t("every", Obj.of("key" to (k.key?.let { term(it) } ?: Null), "value" to term(k.value), "domain" to term(k.domain), "body" to body(k.body)))
            is Block -> t("block", body(k.body))
            is Logic -> t(when (k) { is Logic.And -> "and"; is Logic.Or -> "or" }, Arr(listOf(expr(k.left, 0), expr(k.right, 1))))
        }
        val out = mutableListOf<Pair<Value, Value>>(Str("index") to Num(i), Str("terms") to terms)
        if (e.negated) out += Str("negated") to Bool.TRUE
        if (e.with.isNotEmpty()) out += Str("with") to Arr(e.with.map { Obj.of("target" to term(it.target), "value" to term(it.value)) })
        return Obj(out)
    }

    private fun body(b: Body): Value = Arr(b.mapIndexed { i, e -> expr(e, i) })

    private fun rule(r: Rule): Value {
        val h = r.head
        val head = mutableListOf<Pair<Value, Value>>(
            Str("name") to Str((h.ref.head as Var).name),
            Str("ref") to Arr(listOf(term(h.ref.head)) + h.ref.path.map { term(it) }),
        )
        h.args?.let { head += Str("args") to Arr(it.map { a -> term(a) }) }
        h.key?.let { head += Str("key") to term(it) }
        head += Str("value") to term(h.value ?: Scalar(Bool.TRUE))
        if (h.assign) head += Str("assign") to Bool.TRUE
        val body = (r as? Rule.Defined)?.body.orEmpty().ifEmpty { listOf(Expr(TermExpr(Scalar(Bool.TRUE)))) }
        val out = mutableListOf<Pair<Value, Value>>(Str("head") to Obj(head), Str("body") to body(body))
        when (r) {
            is Rule.Default -> out += Str("default") to Bool.TRUE
            is Rule.Defined -> r.elseRule?.let { out += Str("else") to rule(it) }
        }
        r.annotations?.let { out += Str("annotations") to Arr(listOf(it)) }
        return Obj(out)
    }

    fun module(m: Module): Value {
        val pkgPath = listOf(t("var", Str("data"))) + listOf((m.pkg.head as Var).name).plus(m.pkg.path.map { ((it as Scalar).value as Str).value }).map { t("string", Str(it)) }
        return Obj(listOfNotNull(
            Str("package") to Obj.of("path" to Arr(pkgPath)),
            m.imports.takeIf { it.isNotEmpty() }?.let { Str("imports") to Arr(it.map { i -> Obj(listOfNotNull(Str("path") to term(i.path), i.alias?.let { a -> Str("alias") to Str(a) })) }) },
            Str("rules") to Arr(m.rules.map { rule(it) }),
        ))
    }

    val all = listOf(
        Builtin("rego.parse_module", 2) { args ->
            val m = try { RegoParser.parseModule(args.str(1), args.str(0), builtins) } catch (e: RegoException) { throw BuiltinException(e.fullMessage) }
            module(m)
        },
        // In rules, the compiler replaces these calls with constants at compile time. Queries have no metadata.
        Builtin("rego.metadata.chain", 0) { Arr.EMPTY },
        Builtin("rego.metadata.rule", 0) { Obj.EMPTY },
    )
}
