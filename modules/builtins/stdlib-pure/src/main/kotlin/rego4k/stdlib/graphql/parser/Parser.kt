package rego4k.stdlib.graphql.parser

import rego4k.stdlib.graphql.ast.Argument
import rego4k.stdlib.graphql.ast.ChildValue
import rego4k.stdlib.graphql.ast.Directive
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.ast.Value
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.errors.GraphQLException
import rego4k.stdlib.graphql.parser.TokenKind as K
import rego4k.optins.Rego4kVolatile

/**
 * The parser of gqlparser: the parts that query documents and schema documents share.
 * `QueryParser.kt` and `SchemaParser.kt` hold the documents. The parser throws a [GraphQLException] at the first error.
 */
@Rego4kVolatile class Parser(source: Source) {
    private val lexer = Lexer(source)
    private var peeked: Token? = null

    fun peek(): Token = peeked ?: lexer.next().also { peeked = it }
    fun next(): Token = peek().also { peeked = null }

    fun error(t: Token, msg: String): Nothing = throw GraphQLException(GraphQLError(msg, t.position))
    fun unexpected(t: Token): Nothing = error(t, "Unexpected $t")

    fun skip(k: K): Boolean { if (peek().kind == k) { next(); return true }; return false }
    fun expect(k: K): Token { val t = peek(); if (t.kind != k) error(t, "Expected $k, found ${t.kind}"); return next() }
    fun expectKeyword(v: String): Token {
        val t = peek()
        if (t.kind != K.Name || t.value != v) error(t, "Expected \"$v\", found $t")
        return next()
    }
    fun name(): String = expect(K.Name).value

    /** Parses at least one item between [start] and [end], if [start] is present. */
    fun <T> some(start: K, end: K, f: () -> T): List<T> {
        if (!skip(start)) return emptyList()
        val out = ArrayList<T>()
        while (peek().kind != end) {
            if (peek().kind == K.EOF && out.isNotEmpty()) error(peek(), "Expected $end, found ${K.EOF}")
            out += f()
        }
        if (out.isEmpty()) error(peek(), "expected at least one definition, found ${peek().kind}")
        next()
        return out
    }

    /** Parses the items between [start] and [end], if [start] is present. */
    fun <T> many(start: K, end: K, f: () -> T): List<T> {
        if (!skip(start)) return emptyList()
        val out = ArrayList<T>()
        while (peek().kind != end) out += f()
        next()
        return out
    }

    fun description(): String = if (peek().kind == K.Str || peek().kind == K.Block) next().value else ""

    fun operationType(): String {
        val t = expect(K.Name)
        return when (t.value) { "query", "mutation", "subscription" -> t.value; else -> unexpected(t) }
    }

    fun arguments(isConst: Boolean): List<Argument> = many(K.ParenL, K.ParenR) {
        val t = peek()
        val n = name()
        expect(K.Colon)
        Argument(n, valueLiteral(isConst), t.position)
    }

    fun valueLiteral(isConst: Boolean): Value {
        val t = peek()
        return when (t.kind) {
            K.BracketL -> Value("", many(K.BracketL, K.BracketR) { ChildValue("", valueLiteral(isConst)) }, ValueKind.ListValue, t.position)
            K.BraceL -> {
                val children = many(K.BraceL, K.BraceR) {
                    val nameToken = peek()
                    val n = name()
                    expect(K.Colon)
                    ChildValue(n, valueLiteral(isConst), nameToken.position)
                }
                Value("", children, ValueKind.ObjectValue, t.position)
            }
            K.Dollar -> { if (isConst) unexpected(t); next(); Value(name(), emptyList(), ValueKind.Variable, t.position) }
            K.Int -> literal(ValueKind.IntValue)
            K.Float -> literal(ValueKind.FloatValue)
            K.Str -> literal(ValueKind.StringValue)
            K.Block -> literal(ValueKind.BlockValue)
            K.Name -> literal(when (t.value) { "true", "false" -> ValueKind.BooleanValue; "null" -> ValueKind.NullValue; else -> ValueKind.EnumValue })
            else -> unexpected(t)
        }
    }

    private fun literal(kind: ValueKind): Value { val t = next(); return Value(t.value, emptyList(), kind, t.position) }

    /** A type reference. As in gqlparser, the position of a list type is the position of the token after its `[`. */
    fun typeReference(): Type {
        val listType = skip(K.BracketL)
        val position = peek().position
        val base = if (listType) { val e = typeReference(); expect(K.BracketR); Type("", e, false, position) } else Type(name(), null, false, position)
        return if (skip(K.Bang)) base.withNonNull(true) else base
    }

    fun directives(isConst: Boolean): List<Directive> {
        val out = ArrayList<Directive>()
        while (skip(K.At)) {
            val t = peek()
            out += Directive(name(), arguments(isConst), t.position)
        }
        return out
    }
}
