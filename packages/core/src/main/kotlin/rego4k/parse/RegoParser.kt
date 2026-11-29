package rego4k.parse

import rego4k.Bool
import rego4k.Null
import rego4k.Num
import rego4k.RegoException
import rego4k.Str
import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.ast.exprkind.*
import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.optional
import parser4k.ref
import parser4k.str
import parser4k.zeroOrMore
import java.math.BigDecimal

/**
 * A parser for Rego (v1 syntax). It uses parser4k combinators.
 *
 * Whitespace: a newline separates body expressions. Thus an infix operator or a ref suffix
 * must be on the same line as its left operand. Inside brackets and after operators,
 * newlines have no effect.
 */
class RegoParser private constructor(private val file: String, private val src: String) {

    private var furthest = 0
    private var furthestExpected = ""
    private var wildcards = 0
    /** `import future.keywords.and|or|not` or `import rego.v2` sets this value. It enables `and`, `or` and `not { ... }`. */
    private var logicOps = false
    private val lineStarts: IntArray by lazy {
        val starts = mutableListOf(0)
        src.forEachIndexed { i, c -> if (c == '\n') starts += i + 1 }
        starts.toIntArray()
    }

    private fun location(offset: Int): Location {
        var idx = lineStarts.binarySearch(offset)
        if (idx < 0) idx = -idx - 2
        return Location(file, idx + 1, offset - lineStarts[idx] + 1)
    }

    private fun fail(input: Input, expected: String): Output<Nothing>? {
        if (input.offset >= furthest) {
            furthest = input.offset
            furthestExpected = expected
        }
        return null
    }

    // ---------------------------------------------------------------- lexical

    private fun isIdentStart(c: Char) = c == '_' || c.isLetter()
    private fun isIdentPart(c: Char) = c == '_' || c.isLetterOrDigit()

    /** Horizontal whitespace and comments. This never includes a newline. */
    private val hws: Parser<Unit> = Parser { input ->
        var i = input.offset
        val s = input.value
        while (i < s.length) {
            val c = s[i]
            if (c == ' ' || c == '\t' || c == '\r') i++
            else if (c == '#') { while (i < s.length && s[i] != '\n') i++ }
            else break
        }
        Output(Unit, input.copy(offset = i))
    }

    /** Any whitespace, including newlines and comments. */
    private val ws: Parser<Unit> = Parser { input ->
        var i = input.offset
        val s = input.value
        while (i < s.length) {
            val c = s[i]
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') i++
            else if (c == '#') { while (i < s.length && s[i] != '\n') i++ }
            else break
        }
        Output(Unit, input.copy(offset = i))
    }

    private fun tok(s: String): Parser<String> {
        val p = str(s)
        return Parser { input -> p.parse(input) ?: fail(input, "'$s'") }
    }

    /** True if `.identifier` starts at [i]. If a keyword has `.identifier` after it, the keyword is a ref head (for example `not.foo`). */
    private fun dotIdentAt(s: String, i: Int) = i + 1 < s.length && s[i] == '.' && isIdentStart(s[i + 1])

    private fun isReserved(name: String) = name in KEYWORDS || (logicOps && (name == "and" || name == "or"))

    /** A keyword. This is the word without an identifier character after it. If `.ident` follows the word, the word is a ref. */
    private fun kw(word: String): Parser<String> = Parser { input ->
        val end = input.offset + word.length
        if (input.value.startsWith(word, input.offset) && (end >= input.value.length || !isIdentPart(input.value[end])) &&
            !dotIdentAt(input.value, end))
            Output(word, input.copy(offset = end))
        else fail(input, "'$word'")
    }

    /** Any word, including keywords. Refs, packages and imports allow these words after a `.`. */
    private val anyWord: Parser<String> = Parser { input ->
        val s = input.value
        var i = input.offset
        if (i < s.length && isIdentStart(s[i])) {
            i++
            while (i < s.length && isIdentPart(s[i])) i++
            Output(s.substring(input.offset, i), input.copy(offset = i))
        } else fail(input, "identifier")
    }

    private val identifier: Parser<String> = Parser { input ->
        val s = input.value
        var i = input.offset
        if (i < s.length && isIdentStart(s[i])) {
            i++
            while (i < s.length && isIdentPart(s[i])) i++
            val name = s.substring(input.offset, i)
            // A keyword can start a ref (`not.foo`). `contains` is also the name of a builtin function.
            if (isReserved(name) && !dotIdentAt(s, i) && !(name == "contains" && i < s.length && s[i] == '('))
                fail(input, "identifier")
            else Output(name, input.copy(offset = i))
        } else fail(input, "identifier")
    }

    private val number: Parser<Term> = Parser { input ->
        val s = input.value
        var i = input.offset
        fun digits(): Boolean {
            val start = i
            while (i < s.length && s[i].isDigit()) i++
            return i > start
        }
        if (i < s.length && s[i] == '-') i++
        if (i + 1 < s.length && s[i] == '.' && s[i + 1].isDigit()) { i++; digits() } // `.5`
        else {
            if (!digits()) return@Parser fail(input, "number")
            if (i + 1 < s.length && s[i] == '.' && s[i + 1].isDigit()) { i++; digits() }
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            val save = i
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (!digits()) i = save
        }
        if (i < s.length && isIdentPart(s[i])) return@Parser fail(input, "number")
        val text = s.substring(input.offset, i)
        Output(Scalar(Num(BigDecimal(text), text)), input.copy(offset = i))
    }

    private fun readEscape(s: String, i: Int, sb: StringBuilder): Int {
        when (val c = s[i]) {
            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n')
            'r' -> sb.append('\r'); 't' -> sb.append('\t')
            'u' -> return try {
                rego4k.encoding.JsonReader.readUnicodeEscape(s, i + 1, sb)
            } catch (e: rego4k.encoding.JsonReader.JsonError) {
                throw RegoException.parse(location(i), "invalid unicode escape")
            }
            else -> throw RegoException.parse(location(i), "illegal escape sequence '\\$c'")
        }
        return i + 1
    }

    private val doubleQuoted: Parser<String> = Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '"') return@Parser fail(input, "string")
        val sb = StringBuilder()
        var i = input.offset + 1
        while (i < s.length && s[i] != '"') {
            when (s[i]) {
                '\\' -> i = readEscape(s, i + 1, sb)
                '\n' -> throw RegoException.parse(location(i), "non-terminated string")
                else -> sb.append(s[i++])
            }
        }
        if (i >= s.length) throw RegoException.parse(location(input.offset), "non-terminated string")
        Output(sb.toString(), input.copy(offset = i + 1))
    }

    private val rawString: Parser<String> = Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '`') return@Parser fail(input, "string")
        val end = s.indexOf('`', input.offset + 1)
        if (end < 0) throw RegoException.parse(location(input.offset), "non-terminated raw string")
        Output(s.substring(input.offset + 1, end), input.copy(offset = end + 1))
    }

    private val stringLit: Parser<String> = oneOf(doubleQuoted, rawString)

    /** `$"...{expr}..."` or `` $`...{expr}...` `` */
    private val templateString: Parser<Term> = Parser { input ->
        val s = input.value
        val o = input.offset
        if (o + 1 >= s.length || s[o] != '$' || (s[o + 1] != '"' && s[o + 1] != '`')) return@Parser fail(input, "template string")
        val raw = s[o + 1] == '`'
        val close = s[o + 1]
        val parts = mutableListOf<Any>()
        val sb = StringBuilder()
        var i = o + 2
        while (true) {
            if (i >= s.length) throw RegoException.parse(location(o), "non-terminated template string")
            val c = s[i]
            when {
                c == close -> { i++; break }
                c == '\\' && i + 1 < s.length && s[i + 1] == '{' -> { sb.append('{'); i += 2 }
                c == '\\' && !raw -> i = readEscape(s, i + 1, sb)
                c == '\n' && !raw -> throw RegoException.parse(location(i), "non-terminated template string")
                c == '{' -> {
                    if (sb.isNotEmpty()) { parts += sb.toString(); sb.clear() }
                    val inner = inOrder(ws, exprTerm, zeroOrMore(withClause), ws, tok("}")).parse(Input(s, i + 1))
                        ?: throw RegoException.parse(location(furthest), "invalid template expression")
                    val (_, term, withs, _, _) = inner.payload
                    parts += if (withs.isEmpty()) term else Expr(TermExpr(term), with = withs, location = location(i))
                    i = inner.nextInput.offset
                }
                else -> { sb.append(c); i++ }
            }
        }
        if (sb.isNotEmpty()) parts += sb.toString()
        Output(TemplateString(parts), input.copy(offset = i))
    }

    // ----------------------------------------------------------------- terms

    private fun newWildcard() = Var("\$_${wildcards++}")

    private val varTerm: Parser<Term> = identifier.map { if (it == "_") newWildcard() else Var(it) }

    private val scalar: Parser<Term> = oneOf(
        number,
        stringLit.map { Scalar(Str(it)) },
        kw("true").map { Scalar(Bool.TRUE) },
        kw("false").map { Scalar(Bool.FALSE) },
        kw("null").map { Scalar(Null) },
    )

    private fun <T> commaList(item: Parser<T>): Parser<List<T>> = Parser { input ->
        val out = mutableListOf<T>()
        var cur = input
        val first = item.parse(cur) ?: return@Parser Output(out, input)
        out += first.payload
        cur = first.nextInput
        while (true) {
            val comma = inOrder(ws, char(','), ws).parse(cur) ?: break
            val next = item.parse(comma.nextInput)
            if (next == null) { cur = comma.nextInput; break } // trailing comma
            out += next.payload
            cur = next.nextInput
        }
        Output(out, cur)
    }

    /** A comprehension body. A `;` or a newline separates its expressions. */
    private val bodyParser: Parser<Body> = Parser { input ->
        val out = mutableListOf<Expr>()
        val first = statement.parse(input) ?: return@Parser fail(input, "expression")
        out += first.payload
        var cur = first.nextInput
        while (true) {
            val sep = inOrder(hws, oneOf(char(';'), char('\n')), ws).parse(cur) ?: break
            val next = statement.parse(sep.nextInput) ?: break
            out += next.payload
            cur = next.nextInput
        }
        Output(out, cur)
    }

    private val braceBody: Parser<Body> =
        inOrder(tok("{"), ws, optional(bodyParser), ws, tok("}")).map { it.val3 ?: emptyList() }

    private val arrayLike: Parser<Term> = Parser { input ->
        val open = inOrder(char('['), ws).parse(input) ?: return@Parser fail(input, "'['")
        // Is this a comprehension?
        val head = andLevel.parse(open.nextInput)
        if (head != null) {
            val bar = inOrder(ws, char('|'), ws).parse(head.nextInput)
            if (bar != null) {
                val body = inOrder(bodyParser, ws, tok("]")).parse(bar.nextInput)
                    ?: return@Parser fail(bar.nextInput, "comprehension body")
                return@Parser Output(ArrayCompr(head.payload, body.payload.val1), body.nextInput)
            }
        }
        val items = inOrder(commaList(exprTerm), ws, tok("]")).parse(open.nextInput) ?: return@Parser null
        Output(ArrayTerm(items.payload.val1), items.nextInput)
    }

    private val braceLike: Parser<Term> = Parser { input ->
        val open = inOrder(char('{'), ws).parse(input) ?: return@Parser fail(input, "'{'")
        char('}').parse(open.nextInput)?.let { return@Parser Output(ObjectTerm(emptyList()), it.nextInput) }
        val first = andLevel.parse(open.nextInput) ?: return@Parser fail(open.nextInput, "term")
        val colon = inOrder(ws, char(':'), ws).parse(first.nextInput)
        if (colon != null) {
            val value = andLevel.parse(colon.nextInput) ?: return@Parser fail(colon.nextInput, "term")
            inOrder(ws, char('|'), ws).parse(value.nextInput)?.let { bar ->
                val body = inOrder(bodyParser, ws, tok("}")).parse(bar.nextInput) ?: return@Parser fail(bar.nextInput, "body")
                return@Parser Output(ObjectCompr(first.payload, value.payload, body.payload.val1), body.nextInput)
            }
            val entry = inOrder(exprTerm, ws, char(':'), ws, exprTerm).map { it.val1 to it.val5 }
            val items = inOrder(commaList(entry), ws, tok("}")).parse(open.nextInput) ?: return@Parser null
            return@Parser Output(ObjectTerm(items.payload.val1), items.nextInput)
        }
        inOrder(ws, char('|'), ws).parse(first.nextInput)?.let { bar ->
            val body = inOrder(bodyParser, ws, tok("}")).parse(bar.nextInput) ?: return@Parser fail(bar.nextInput, "body")
            return@Parser Output(SetCompr(first.payload, body.payload.val1), body.nextInput)
        }
        val items = inOrder(commaList(exprTerm), ws, tok("}")).parse(open.nextInput) ?: return@Parser null
        Output(SetTerm(items.payload.val1), items.nextInput)
    }

    /** `(t)`, or `(k, v in xs)`. */
    private val parens: Parser<Term> = Parser { input ->
        val open = inOrder(char('('), ws).parse(input) ?: return@Parser fail(input, "'('")
        val first = exprTerm.parse(open.nextInput) ?: return@Parser null
        var t = first.payload
        var cur = first.nextInput
        inOrder(ws, char(','), ws, exprTerm).parse(cur)?.let { out ->
            val right = out.payload.val4
            if (right is Call && right.opName == "internal.member_2") {
                t = Call(Ref(Var("internal.member_3"), emptyList()), listOf(t) + right.args, location(input.offset))
                cur = out.nextInput
            }
        }
        val close = inOrder(ws, tok(")")).parse(cur) ?: return@Parser null
        Output(t, close.nextInput)
    }

    private val primary: Parser<Term> = oneOf(templateString, scalar, varTerm, arrayLike, braceLike, parens)

    private sealed interface Suffix
    private data class Dot(val t: Term) : Suffix
    private data class Args(val args: List<Term>, val offset: Int) : Suffix

    private val suffix: Parser<Suffix> = oneOf(
        inOrder(char('.'), anyWord).map { Dot(Scalar(Str(it.val2))) },
        inOrder(char('['), ws, ref { exprTerm }, ws, tok("]")).map { Dot(it.val3) },
        Parser { input ->
            inOrder(char('('), ws, commaList(ref { exprTerm }), ws, tok(")")).parse(input)
                ?.let { Output(Args(it.payload.val3, input.offset), it.nextInput) }
        },
    )

    /** A primary with ref suffixes and call argument lists after it. A suffix must not have whitespace before it. */
    private val term: Parser<Term> = Parser { input ->
        val p = primary.parse(input) ?: return@Parser null
        var t = p.payload
        var cur = p.nextInput
        while (true) {
            val s = suffix.parse(cur) ?: break
            t = when (val sx = s.payload) {
                is Dot -> when (t) {
                    is Ref -> t.append(sx.t)
                    else -> Ref(t, listOf(sx.t))
                }
                is Args -> {
                    val op = when (t) {
                        is Var -> Ref(t, emptyList())
                        is Ref -> if (t.head is Var && t.path.all { it is Scalar && it.value is Str }) t else return@Parser fail(cur, "call operator")
                        else -> return@Parser fail(cur, "call operator")
                    }
                    if (op.path.isEmpty() && (op.head as Var).name == "set" && sx.args.isEmpty()) SetTerm(emptyList())
                    else Call(op, sx.args, location(sx.offset))
                }
            }
            cur = s.nextInput
        }
        Output(t, cur)
    }

    private val unary: Parser<Term> = oneOf(
        term,
        Parser { input ->
            inOrder(char('-'), term).parse(input)?.let { out ->
                val t = out.payload.val2
                val negated = if (t is Scalar && t.value is Num) Scalar(Num(t.value.value.negate()))
                else Call(Ref(Var("minus"), emptyList()), listOf(Scalar(Num.ZERO), t), location(input.offset))
                Output(negated, out.nextInput)
            }
        },
    )

    private fun binaryLevel(operand: Parser<Term>, ops: List<Pair<String, String>>): Parser<Term> = Parser { input ->
        val first = operand.parse(input) ?: return@Parser null
        var left = first.payload
        var cur = first.nextInput
        loop@ while (true) {
            val afterWs = hws.parse(cur)!!.nextInput
            for ((sym, name) in ops) {
                val op = (if (sym.first().isLetter()) kw(sym) else str(sym)).parse(afterWs) ?: continue
                val s = op.nextInput
                // The order of the operators prevents `=` as the start of `==` and similar operators. But do not accept `:=` or `=` here.
                if (sym == "|" && s.offset < s.value.length && s.value[s.offset] == '|') continue
                val right = inOrder(ws, operand).parse(s) ?: continue
                left = Call(Ref(Var(name), emptyList()), listOf(left, right.payload.val2), location(afterWs.offset))
                cur = right.nextInput
                continue@loop
            }
            break
        }
        Output(left, cur)
    }

    private val mulLevel = binaryLevel(unary, listOf("*" to "mul", "/" to "div", "%" to "rem"))
    private val addLevel = binaryLevel(mulLevel, listOf("+" to "plus", "-" to "minus"))
    private val relLevel = binaryLevel(
        addLevel,
        listOf("==" to "equal", "!=" to "neq", "<=" to "lte", ">=" to "gte", "<" to "lt", ">" to "gt"),
    )
    private val andLevel: Parser<Term> = binaryLevel(relLevel, listOf("&" to "and"))
    private val orLevel: Parser<Term> = binaryLevel(andLevel, listOf("|" to "or"))
    private val exprTerm: Parser<Term> = binaryLevel(orLevel, listOf("in" to "internal.member_2"))

    // ------------------------------------------------------------ statements

    private val refTerm: Parser<Ref> = Parser { input ->
        val t = term.parse(input) ?: return@Parser null
        when (val p = t.payload) {
            is Ref -> Output(p, t.nextInput)
            is Var -> Output(Ref(p, emptyList()), t.nextInput)
            else -> fail(input, "reference")
        }
    }

    private val withClause: Parser<With> =
        inOrder(ws, kw("with"), ws, refTerm, ws, kw("as"), ws, exprTerm).map { With(it.val4, it.val8) }

    private val someParser: Parser<ExprKind> = Parser { input ->
        val out = inOrder(kw("some"), ws, commaList(term), optional(inOrder(hws, kw("in"), ws, orLevel))).parse(input)
            ?: return@Parser null
        val (_, _, terms, inPart) = out.payload
        if (inPart != null) {
            val kind = when (terms.size) {
                1 -> SomeIn(null, terms[0], inPart.val4)
                2 -> SomeIn(terms[0], terms[1], inPart.val4)
                else -> return@Parser fail(input, "some x in xs")
            }
            Output(kind, out.nextInput)
        } else {
            if (terms.isEmpty() || terms.any { it !is Var }) return@Parser fail(input, "variable")
            Output(SomeDecl(terms.map { it as Var }), out.nextInput)
        }
    }

    private val everyParser: Parser<ExprKind> = Parser { input ->
        val head = inOrder(kw("every"), ws, commaList(term), hws, kw("in"), ws).parse(input) ?: return@Parser null
        val rest = inOrder(orLevel, ws, braceBody).parse(head.nextInput) ?: return@Parser fail(head.nextInput, "every domain and body")
        val terms = head.payload.val3
        val (domain, _, body) = rest.payload
        val kind = when (terms.size) {
            1 -> Every(null, terms[0], domain, body)
            2 -> Every(terms[0], terms[1], domain, body)
            else -> return@Parser fail(input, "every x in xs")
        }
        Output(kind, rest.nextInput)
    }

    private val unification: Parser<Term> = Parser { input ->
        val left = exprTerm.parse(input) ?: return@Parser null
        // `k, v in xs`
        inOrder(ws, char(','), ws, exprTerm).parse(left.nextInput)?.let { out ->
            val right = out.payload.val4
            if (right is Call && right.opName == "internal.member_2") {
                return@Parser Output(
                    Call(Ref(Var("internal.member_3"), emptyList()), listOf(left.payload) + right.args, location(input.offset)),
                    out.nextInput,
                )
            }
        }
        val afterWs = hws.parse(left.nextInput)!!.nextInput
        val s = afterWs.value
        val o = afterWs.offset
        val op = when {
            s.startsWith(":=", o) -> "assign"
            s.startsWith("=", o) && !s.startsWith("==", o) -> "eq"
            else -> return@Parser left
        }
        val right = inOrder(ws, exprTerm).parse(afterWs.copy(offset = o + if (op == "assign") 2 else 1))
            ?: return@Parser fail(afterWs, "term")
        Output(Call(Ref(Var(op), emptyList()), listOf(left.payload, right.payload.val2), location(input.offset)), right.nextInput)
    }

    private val statement: Parser<Expr> = Parser { input -> if (logicOps) logicStatement.parse(input) else simpleStatement.parse(input) }

    private val simpleStatement: Parser<Expr> = Parser { input ->
        val notKw = inOrder(kw("not"), ws).parse(input)
        val start = notKw?.nextInput ?: input
        val kind = (if (notKw == null) oneOf(someParser, everyParser) else null)?.parse(start)
            ?: unification.map<Term, ExprKind> { TermExpr(it) }.parse(start)
            ?: return@Parser null
        val withs = zeroOrMore(withClause).parse(kind.nextInput)!!
        Output(Expr(kind.payload, notKw != null, withs.payload, location(input.offset)), withs.nextInput)
    }

    // --------------------------------------------------------- and / or / not { }

    private val withs: Parser<List<With>> = zeroOrMore(withClause)

    private fun attachWiths(e: Expr, ws: List<With>): Expr =
        if (ws.isEmpty()) e else if (e.with.isEmpty()) e.copy(with = ws) else Expr(Block(listOf(e)), with = ws, location = e.location)

    private val logicStatement: Parser<Expr> = Parser { input ->
        val e = orExpr.parse(input) ?: return@Parser null
        val w = withs.parse(e.nextInput)!!
        Output(attachWiths(e.payload, w.payload), w.nextInput)
    }

    private fun logicChain(firstOperand: Parser<Expr>, operand: Parser<Expr>, word: String, logic: (Expr, Expr) -> Logic): Parser<Expr> = Parser { input ->
        val first = firstOperand.parse(input) ?: return@Parser null
        var left = first.payload
        var cur = first.nextInput
        while (true) {
            val op = inOrder(hws, kw(word), ws).parse(cur) ?: break
            val right = operand.parse(op.nextInput) ?: return@Parser fail(op.nextInput, "expression")
            left = Expr(logic(left, right.payload), location = location(input.offset))
            cur = right.nextInput
        }
        Output(left, cur)
    }

    // After `and` or `or`, a `{` always starts a block operand, not a set literal.
    private val orExpr: Parser<Expr> = logicChain(ref { andExpr }, ref { andExprAfterOp }, "or", Logic::Or)
    private val andExpr: Parser<Expr> = logicChain(ref { logicOperand }, ref { blockOperand }, "and", Logic::And)
    private val andExprAfterOp: Parser<Expr> = logicChain(ref { blockOperand }, ref { blockOperand }, "and", Logic::And)

    private fun followedByLogicOp(input: Input): Boolean {
        val i = hws.parse(input)!!.nextInput
        return kw("and").parse(i) != null || kw("or").parse(i) != null
    }

    private fun operand(underNot: Boolean): Parser<Expr> = Parser { input ->
        val loc = location(input.offset)
        inOrder(kw("not"), ws).parse(input)?.let { n ->
            val inner = operand(true).parse(n.nextInput) ?: return@Parser fail(n.nextInput, "expression")
            val e = inner.payload
            return@Parser Output(if (e.negated) Expr(Block(listOf(e)), negated = true, location = loc) else e.copy(negated = true), inner.nextInput)
        }
        oneOf(someParser, everyParser).parse(input)?.let { return@Parser Output(Expr(it.payload, location = loc), it.nextInput) }
        val c = input.value.getOrNull(input.offset)
        if (c == '{') {
            inOrder(char('{'), ws, bodyParser, ws, tok("}")).parse(input)?.let { b ->
                if (underNot || followedByLogicOp(b.nextInput)) return@Parser Output(Expr(Block(b.payload.val3), location = loc), b.nextInput)
            }
        }
        unification.parse(input)?.let { return@Parser Output(Expr(TermExpr(it.payload), location = loc), it.nextInput) }
        if (c == '(') {
            inOrder(char('('), ws, orExpr, withs, ws, tok(")")).parse(input)?.let { g ->
                val (_, _, e, w, _, _) = g.payload
                return@Parser Output(attachWiths(e, w), g.nextInput)
            }
        }
        null
    }

    private val logicOperand: Parser<Expr> = operand(false)
    private val blockOperand: Parser<Expr> = operand(true)

    // ----------------------------------------------------------------- rules

    private val assignOp: Parser<Boolean> = Parser { input ->
        val s = input.value
        val o = input.offset
        when {
            s.startsWith(":=", o) -> Output(true, input.copy(offset = o + 2))
            s.startsWith("=", o) && !s.startsWith("==", o) -> Output(false, input.copy(offset = o + 1))
            else -> fail(input, "':=' or '='")
        }
    }

    private val ruleBody: Parser<Body> = oneOf(
        inOrder(ws, kw("if"), ws, oneOf(braceBody, statement.map { listOf(it) })).map { it.val4 },
        inOrder(hws, braceBody).map { it.val2 },
    )

    private val elseClause: Parser<Pair<Pair<Boolean, Term>?, Body>> = Parser { input ->
        val e = inOrder(ws, kw("else")).parse(input) ?: return@Parser null
        val value = inOrder(hws, assignOp, ws, exprTerm).parse(e.nextInput)
        val afterValue = value?.nextInput ?: e.nextInput
        val body = ruleBody.parse(afterValue)
        Output((value?.payload?.let { it.val2 to it.val4 }) to (body?.payload ?: emptyList()), body?.nextInput ?: afterValue)
    }

    private val ruleHeadRef: Parser<Ref> = Parser { input ->
        val name = identifier.parse(input) ?: return@Parser null
        val path = zeroOrMore(
            oneOf(
                inOrder(char('.'), anyWord).map<_, Term> { Scalar(Str(it.val2)) },
                inOrder(char('['), ws, exprTerm, ws, tok("]")).map<_, Term> { it.val3 },
            )
        ).parse(name.nextInput)!!
        Output(Ref(Var(name.payload), path.payload), path.nextInput)
    }

    private val args: Parser<List<Term>> = inOrder(char('('), ws, commaList(exprTerm), ws, tok(")")).map { it.val3 }

    private val defaultRule: Parser<Rule> = Parser { input ->
        val out = inOrder(kw("default"), ws, ruleHeadRef, optional(args), hws, assignOp, ws, exprTerm).parse(input)
            ?: return@Parser null
        val p = out.payload
        Output(Rule.Default(Head(p.val3, p.val4, null, p.val8, p.val6), location = location(input.offset)), out.nextInput)
    }

    private val normalRule: Parser<Rule> = Parser { input ->
        val loc = location(input.offset)
        val headRef = ruleHeadRef.parse(input) ?: return@Parser null
        val fnArgs = args.parse(headRef.nextInput)
        var cur = fnArgs?.nextInput ?: headRef.nextInput
        val contains = inOrder(hws, kw("contains"), ws, exprTerm).parse(cur)
        cur = contains?.nextInput ?: cur
        val value = inOrder(hws, assignOp, ws, exprTerm).parse(cur)
        cur = value?.nextInput ?: cur
        val body = ruleBody.parse(cur)
        cur = body?.nextInput ?: cur
        if (fnArgs == null && contains == null && value == null && body == null) return@Parser fail(cur, "rule")
        val elses = mutableListOf<Pair<Pair<Boolean, Term>?, Body>>()
        while (true) {
            val e = elseClause.parse(cur) ?: break
            elses += e.payload
            cur = e.nextInput
        }
        val head = Head(
            ref = headRef.payload,
            args = fnArgs?.payload,
            key = contains?.payload?.val4,
            value = value?.payload?.val4,
            assign = value?.payload?.val2 ?: false,
        )
        val elseRule = elses.foldRight(null as Rule.Defined?) { (v, b), next ->
            Rule.Defined(head.copy(value = v?.second ?: Scalar(Bool.TRUE), assign = v?.first ?: false), b, elseRule = next, location = loc)
        }
        Output(Rule.Defined(head, body?.payload ?: emptyList(), elseRule = elseRule, location = loc), cur)
    }

    private val packageDecl: Parser<Ref> = inOrder(kw("package"), ws, refTerm).map { it.val3 }

    private val importDecl: Parser<Import> =
        inOrder(kw("import"), ws, refTerm, optional(inOrder(ws, kw("as"), ws, identifier))).map {
            val name = (it.val3.head as? Var)?.name + it.val3.path.joinToString("") { p -> "." + ((p as? Scalar)?.value as? Str)?.value }
            if (name in LOGIC_IMPORTS) logicOps = true
            Import(it.val3, it.val4?.val4)
        }

    private sealed interface Stmt
    private data class ImportStmt(val i: Import) : Stmt
    private fun withAnnotations(r: Rule, a: rego4k.Value): Rule = when (r) {
        is Rule.Default -> r.copy(annotations = a)
        is Rule.Defined -> r.copy(annotations = a)
    }

    private data class RuleStmt(val r: Rule) : Stmt

    private val moduleStmt: Parser<Stmt> = oneOf(
        importDecl.map { ImportStmt(it) },
        defaultRule.map { RuleStmt(it) },
        normalRule.map { RuleStmt(it) },
    )

    private fun <T> parseAll(parser: Parser<T>): T {
        val out = inOrder(ws, parser, ws).parse(Input(src))
        if (out == null || out.nextInput.offset < src.length) {
            val at = maxOf(furthest, out?.nextInput?.offset ?: 0)
            val near = src.substring(at).takeWhile { it != '\n' }.take(30)
            if (src.substring(at).isBlank()) {
                val expected = if (furthestExpected == "identifier") "ident" else furthestExpected
                throw RegoException.parse(location(at), "unexpected eof token: expected $expected")
            }
            throw RegoException.parse(location(at), "unexpected input near '$near' (expected $furthestExpected)")
        }
        return out.payload.val2
    }

    private fun module(): Module {
        val annotations = Annotations.scan(src, file)
        val pkgLine = intArrayOf(0)
        val pkg = Parser { input -> packageDecl.parse(input)?.also { pkgLine[0] = location(input.offset).row } }
        val parsed = parseAll(inOrder(pkg, zeroOrMore(inOrder(ws, moduleStmt).map { it.val2 })))
        val stmts = parsed.val2
        return Module(
            pkg = parsed.val1,
            imports = stmts.filterIsInstance<ImportStmt>().map { it.i },
            rules = stmts.filterIsInstance<RuleStmt>().map { st ->
                annotations[st.r.location?.row]?.let { withAnnotations(st.r, Annotations.normalize(it, "rule")) } ?: st.r
            },
            file = file,
            annotations = annotations[pkgLine[0]]?.let { Annotations.normalize(it, "package") },
        )
    }

    companion object {
        private val LOGIC_IMPORTS = setOf("future.keywords", "future.keywords.and", "future.keywords.or", "future.keywords.not", "rego.v2")

        val KEYWORDS = setOf(
            "as", "default", "else", "false", "import", "package", "not", "null", "true", "with", "some", "in",
            "every", "contains", "if",
        )

        fun parseModule(source: String, file: String = "module.rego"): Module = RegoParser(file, source).module()

        fun parseQuery(source: String): Body = RegoParser("query", source).let { p -> p.parseAll(p.bodyParser) }

        fun parseTerm(source: String): Term = RegoParser("term", source).let { p -> p.parseAll(p.exprTerm) }
    }
}

// For 2 or 3 parsers, the parser4k `inOrder` gives a `Pair` or a `Triple`. For more parsers, it gives a forkhandles `TupleN`.
// These functions give all of them the same accessors.
private val <A> Pair<A, *>.val1: A get() = first
private val <B> Pair<*, B>.val2: B get() = second
private val <A> Triple<A, *, *>.val1: A get() = first
private val <B> Triple<*, B, *>.val2: B get() = second
private val <C> Triple<*, *, C>.val3: C get() = third
