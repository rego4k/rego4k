package rego4k.ast.encodings

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.values.*
import rego4k.ast.sources.Comment
import rego4k.ast.sources.Location
import rego4k.ast.traversals.compareTerms
import java.util.Base64
import rego4k.optins.Rego4kVolatile

/**
 * Writes a parsed module, or a node of it, as OPA AST JSON, as `opa parse --format json` does.
 * If [notNodes] is true, each `not` becomes a `not` node, as in a module that enables `not { }`
 * (see [Import.enablesNotBodies]). If not, it becomes a negated expression. A `not` with a body is always a `not` node.
 * If [locations] is true, each node has its `location`, with its text in base64, as `opa parse --json-include locations`
 * writes it. As in OPA, a `not`, an `and` and an `or` node have no location.
 * [varName] gives the name of each var, for example OPA's name of a var that the compiler made. By default, it gives
 * OPA's name of a wildcard of the parser: `$0`.
 */
@Rego4kVolatile class AstJson(
    private val notNodes: Boolean,
    private val locations: Boolean = false,
    private val varName: (String) -> String = { name -> WILDCARD.replace(name) { "$" + it.groupValues[1] } },
) {
    private fun t(type: String, value: Value? = null): Obj =
        Obj(listOfNotNull(Str("type") to Str(type), value?.let { Str("value") to it }))

    /** [node] with the member `location`, if [locations] is true and the node has a location. */
    private fun Obj.at(location: Location?): Obj = if (locations && location != null) with(Str("location"), location(location)) else this

    /** A location, as OPA writes it: the file, the row, the column and the bytes of the text in base64, if it has a text. */
    private fun location(l: Location): Obj = Obj(listOfNotNull(
        Str("file") to Str(l.file),
        Str("row") to Num(l.row),
        Str("col") to Num(l.col),
        l.text.takeIf { it.isNotEmpty() }?.let { Str("text") to Str(Base64.getEncoder().encodeToString(it.toString().toByteArray(Charsets.UTF_8))) },
    ))

    /** The term [x]. A scalar term can hold a collection, which the compiler made of constant terms. */
    fun term(x: Term): Value = when (x) {
        is Scalar -> value(x.value)
        is Var -> t("var", Str(varName(x.name)))
        is Ref -> t("ref", Arr(listOf(term(x.head)) + x.path.map { term(it) }))
        is ArrayTerm -> t("array", Arr(x.items.map { term(it) }))
        is SetTerm -> t("set", Arr(x.items.sortedWith(::compareTerms).map { term(it) }))
        is ObjectTerm -> t("object", Arr(x.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.map { Arr(listOf(term(it.first), term(it.second))) }))
        is ArrayCompr -> t("arraycomprehension", Obj.of("term" to term(x.head), "body" to body(x.body)))
        is SetCompr -> t("setcomprehension", Obj.of("term" to term(x.head), "body" to body(x.body)))
        is ObjectCompr -> t("objectcomprehension", Obj.of("key" to term(x.key), "value" to term(x.value), "body" to body(x.body)))
        is Call -> t("call", Arr(listOf(term(x.op)) + x.args.map { term(it) }))
        is TemplateString -> t("templatestring", templateString(x))
    }.let { (it as? Obj)?.at(x.location) ?: it }

    /**
     * The value of a template string: its parts and whether it is a raw template (`multi_line`). A text part is a string
     * term. As in OPA, a placeholder with a scalar is the scalar, and each other placeholder is an expression.
     */
    private fun templateString(x: TemplateString): Obj {
        val texts = x.textLocations.iterator()
        val parts = x.parts.map { part ->
            when (part) {
                is Scalar -> term(part)
                is Term -> expr(Expr(TermExpr(part), location = part.location), 0)
                is Expr -> expr(part, 0)
                else -> t("string", Str(part.toString())).at(if (texts.hasNext()) texts.next() else null)
            }
        }
        return Obj.of("parts" to Arr(parts), "multi_line" to Bool(x.location?.text?.startsWith("$`") == true))
    }

    /** The value [v] as a term, for example `{"type": "array", "value": [...]}`. */
    fun value(v: Value): Value = when (v) {
        is Null -> t("null", Obj.EMPTY)
        is Bool -> t("boolean", v)
        is Num -> t("number", v)
        is Str -> t("string", v)
        is Arr -> t("array", Arr(v.items.map(::value)))
        is SetV -> t("set", Arr(v.toList().map(::value)))
        is Obj -> t("object", Arr(v.entries.map { (k, x) -> Arr(listOf(value(k), value(x))) }))
    }

    /** The expression [e] at the [index] of its body. */
    fun expr(e: Expr, i: Int): Value {
        // A negated expression of OPA has the `with` modifiers of the `not`.
        val negated = e.kind as? Not
        if (negated != null && !notNodes && negated.expr.kind !is Block) return (expr(negated.expr.copy(with = e.with), i) as Obj).with(Str("negated"), Bool.TRUE)
        val terms: Value = when (val k = e.kind) {
            is TermExpr -> (k.term as? Call)?.let { c -> Arr(listOf(term(c.op)) + c.args.map { term(it) }) } ?: term(k.term)
            is SomeDecl -> Obj.of("symbols" to Arr(k.vars.map { term(it) })).at(k.location)
            is SomeIn -> Obj.of("symbols" to Arr(listOf(someIn(k)))).at(k.location)
            is Every -> Obj.of("key" to (k.key?.let { term(it) } ?: Null), "value" to term(k.value), "domain" to term(k.domain), "body" to body(k.body)).at(k.location)
            is Block -> t("block", body(k.body))
            is Not -> notNode(k.expr)
            is Logic -> Obj(listOfNotNull(
                Str("type") to Str(when (k) { is Logic.And -> "and"; is Logic.Or -> "or" }),
                Str("lhs") to operand(k.left),
                Str("rhs") to operand(k.right),
                if (k.left.kind is Block && !k.left.generated) Str("explicit_lhs") to Bool.TRUE else null,
                if (k.right.kind is Block && !k.right.generated) Str("explicit_rhs") to Bool.TRUE else null,
            ))
        }
        val out = mutableListOf<Pair<Value, Value>>(Str("index") to Num(i), Str("terms") to terms)
        if (e.generated) out += Str("generated") to Bool.TRUE
        if (e.with.isNotEmpty()) out += Str("with") to Arr(e.with.map { Obj.of("target" to term(it.target), "value" to term(it.value)).at(it.location) })
        return Obj(out).at(e.location)
    }

    /**
     * The symbol of `some ... in ...`, as OPA's parser makes it: a call of `internal.member_2` with the value and the
     * collection, or of `internal.member_3` with the key too. Each part of the operator has the location of `in`.
     */
    private fun someIn(k: SomeIn): Value {
        val args = listOfNotNull(k.key, k.value, k.collection)
        fun part(type: String, value: String) = t(type, Str(value)).at(k.inLocation)
        val op = t("ref", Arr(listOf(part("var", "internal"), part("string", "member_${args.size}")))).at(k.inLocation)
        return t("call", Arr(listOf(op) + args.map { term(it) })).at(k.membershipLocation)
    }

    /** OPA's `not` node. For a block after `not`, the node has the expressions of the block, and an explicit body. */
    private fun notNode(e: Expr): Obj = Obj.of("type" to Str("not"), "body" to operand(e), "explicit_body" to Bool(e.kind is Block))

    /** The body of an operand of `not`, `and` or `or`: the expressions of a block, or else the operand. */
    private fun operand(e: Expr): Value = body((e.kind as? Block)?.body ?: listOf(e))

    /** The OPA AST JSON of the body [b]: an array with the JSON of each expression and its index. */
    fun body(b: Body): Value = Arr(b.mapIndexed { i, e -> expr(e, i) })

    /** The OPA AST JSON of the rule [r]. [r] is an `else` branch if [isElse] is true. */
    fun rule(r: Rule, isElse: Boolean = false): Value {
        val h = r.head
        // OPA's head has a name if its ref has one part, or two parts and a value, as in `p[x] := y`.
        val named = h.ref.path.isEmpty() || h.ref.path.size == 1 && h.value != null && h.args == null
        val head = mutableListOf<Pair<Value, Value>>()
        if (named) head += Str("name") to Str((h.ref.head as Var).name)
        head += Str("ref") to Arr(listOf(term(h.ref.head)) + h.ref.path.map { term(it) })
        h.args?.let { head += Str("args") to Arr(it.map { a -> term(a) }) }
        // As OPA's parser does, a ref head with two parts has the second part as its key, for example `x` of `p[x] if`.
        // With `if`, a key that is a scalar is not a key.
        val defined = (r as? Rule.Defined)?.body.orEmpty()
        val key = h.key ?: h.ref.path.singleOrNull()?.takeIf { h.args == null && (defined.isEmpty() || it !is Scalar) }
        key?.let { head += Str("key") to term(it) }
        // A rule of a set (`p contains x`) has a key and no value. Another rule without a value has the value `true`.
        // As in OPA, this `true` has the location of the head in `p[x] if` and in a more body (a rule without a span).
        val generatedValueAt = h.location.takeIf { h.ref.path.size == 1 && h.args == null && defined.isNotEmpty() && !isElse || r.span == null && !isElse }
        val value = h.value ?: Scalar(Bool.TRUE, generatedValueAt).takeIf { h.key == null }
        value?.let { head += Str("value") to term(it) }
        if (h.assign) head += Str("assign") to Bool.TRUE
        // A rule without a body has the body `true`, which OPA marks as generated. Its location depends on the rule, as
        // in OPA: the rule for a default rule and an `else` branch, the name for `p contains x`, and else the value.
        val generatedAt = when {
            r is Rule.Default || isElse -> r.location
            h.key != null -> h.ref.head.location
            else -> h.value?.location
        }
        val generated = Obj.of("generated" to Bool.TRUE, "index" to Num.ZERO, "terms" to t("boolean", Bool.TRUE).at(generatedAt)).at(generatedAt)
        val out = mutableListOf<Pair<Value, Value>>(Str("head") to Obj(head).at(h.location), Str("body") to if (defined.isEmpty()) Arr(listOf(generated)) else body(defined))
        when (r) {
            is Rule.Default -> out += Str("default") to Bool.TRUE
            is Rule.Defined -> r.elseRule?.let { out += Str("else") to rule(it, isElse = true) }
        }
        if (r.annotations.isNotEmpty()) out += Str("annotations") to Arr(r.annotations.map(::annotation))
        return Obj(out).at(r.location)
    }

    /** The annotations of a `# METADATA` block, with the location of the block. */
    private fun annotation(a: rego4k.ast.annotations.Annotation): Value = (a.value as? Obj)?.at(a.location) ?: a.value

    /**
     * The OPA AST JSON of the module [m]. As in OPA, `annotations` holds the annotations of the package and of each rule.
     * The path of the package starts with `data`, which has the location of the first part of the path.
     */
    fun module(m: Module): Value {
        val first = m.pkg.head.location
        val pkgPath = listOf(t("var", Str("data")).at(first), t("string", Str((m.pkg.head as Var).name)).at(first)) +
            m.pkg.path.map { t("string", (it as Scalar).value as Str).at(it.location) }
        val annotations = m.annotations + m.rules.flatMap { it.annotations }
        return Obj(listOfNotNull(
            Str("package") to Obj.of("path" to Arr(pkgPath)).at(m.packageLocation),
            m.imports.takeIf { it.isNotEmpty() }?.let { Str("imports") to Arr(it.map(::import)) },
            annotations.takeIf { it.isNotEmpty() }?.let { Str("annotations") to Arr(it.map(::annotation)) },
            m.rules.takeIf { it.isNotEmpty() }?.let { Str("rules") to Arr(it.map { r -> rule(r) }) },
            m.comments.takeIf { it.isNotEmpty() }?.let { Str("comments") to Arr(it.map(::comment)) },
        ))
    }

    /** An import, with the location of the keyword `import` and of the alias. */
    private fun import(i: Import): Value {
        val out = Obj(listOfNotNull(Str("path") to term(i.path), i.alias?.let { a -> Str("alias") to Str(a) })).at(i.location)
        return if (locations && i.aliasLocation != null) out.with(Str("alias_location"), location(i.aliasLocation)) else out
    }

    /**
     * A comment, as OPA writes it: the location, and the bytes of the text after the `#` in base64. OPA always writes the
     * location of a comment. Its text, from the `#` to the end of the row, is there only if [locations] is true.
     */
    private fun comment(c: Comment) = Obj.of(
        "Location" to if (locations) location(c.location) else location(c.location.copy(text = "")),
        "Text" to Str(Base64.getEncoder().encodeToString(c.text.toByteArray(Charsets.UTF_8))),
    )

    private companion object {
        /** A wildcard `_` of rego4k's parser, `$_0`. OPA's parser names it `$0`. */
        val WILDCARD = Regex("^[$]_(\\d+)$")
    }
}
