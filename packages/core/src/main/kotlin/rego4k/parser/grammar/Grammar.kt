package rego4k.parser.grammar

import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import rego4k.errors.RegoException
import rego4k.ast.terms.Var
import java.util.IdentityHashMap
import kotlin.reflect.KProperty
import rego4k.ast.sources.Location

/**
 * One parse of one source text: the state of the parse, and the parsers of the grammar.
 *
 * Each parser is an extension property on this class, in the file of the AST class that it parses.
 * Declare a parser with [parser]. The grammar builds each parser one time, when the parse first uses it.
 * Thus a parser can refer to a parser in a different file, and the order of declarations has no effect.
 * If two parsers refer to each other when they are built, use `ref { }` for one of the references.
 */
internal class Grammar(val file: String, val src: String) {
    private val parsers = IdentityHashMap<Declaration<*>, Parser<*>>()

    /** The furthest offset where a parser failed, and what it expected there. The error message uses them. */
    var furthest = 0
        private set
    private var furthestExpected = ""

    private var wildcards = 0

    /**
     * The comments of the source text: the offset of each `#`, mapped to the offset after the comment.
     * A comment is a `#` that the whitespace parsers read, so a `#` in a string is not a comment.
     */
    val comments = sortedMapOf<Int, Int>()

    /** `import future.keywords.and|or|not` or `import rego.v2` sets this value. It enables the grammar of `and` and `or`. */
    var logicOps = false

    /** An import that enables `not { ... }` sets this value (see [rego4k.ast.Import.enablesNotBodies]). */
    var notBodies = false

    private val lineStarts: IntArray by lazy {
        val starts = mutableListOf(0)
        src.forEachIndexed { i, c -> if (c == '\n') starts += i + 1 }
        starts.toIntArray()
    }

    fun location(offset: Int): Location {
        var idx = lineStarts.binarySearch(offset)
        if (idx < 0) idx = -idx - 2
        return Location(file, idx + 1, offset - lineStarts[idx] + 1)
    }

    /** Records a failure at [input] for the error message, and returns no output. */
    fun fail(input: Input, expected: String): Output<Nothing>? {
        if (input.offset >= furthest) {
            furthest = input.offset
            furthestExpected = expected
        }
        return null
    }

    /** A new name for `_`. Each `_` is a different variable: `$_0`, `$_1`, ... */
    fun newWildcard() = Var("\$_${wildcards++}")

    /**
     * Parses all of the source text with [parser]. Whitespace and comments can come before and after it.
     * As in OPA, a byte-order mark can start the text. A null character, or a byte-order mark at a different place, is an error.
     */
    fun <T> parseAll(parser: Parser<T>): T {
        src.indexOf('\u0000').takeIf { it >= 0 }?.let { throw RegoException.parse(location(it), "illegal null character") }
        src.indexOf('﻿', 1).takeIf { it >= 0 }?.let { throw RegoException.parse(location(it), "illegal byte-order mark") }
        val out = inOrder(space, parser, space).parse(Input(src, if (src.startsWith('﻿')) 1 else 0))
        if (out == null || out.nextInput.offset < src.length) {
            val at = maxOf(furthest, out?.nextInput?.offset ?: 0)
            val near = src.substring(at).takeWhile { it != '\n' }.take(30)
            if (src.substring(at).isBlank()) {
                val expected = if (furthestExpected == "identifier") "ident" else furthestExpected
                throw RegoException.parse(location(at), "unexpected eof token: expected $expected")
            }
            throw RegoException.parse(location(at), "unexpected input near '$near' (expected $furthestExpected)")
        }
        val (_, result, _) = out.payload
        return result
    }

    /** A parser of the grammar. See [parser]. */
    class Declaration<T>(private val build: Grammar.() -> Parser<T>) {
        @Suppress("UNCHECKED_CAST")
        operator fun getValue(grammar: Grammar, property: KProperty<*>): Parser<T> =
            grammar.parsers.getOrPut(this) { grammar.build() } as Parser<T>
    }
}

/** Declares a parser of the grammar: `internal val Grammar.every: Parser<ExprKind> by parser { ... }`. */
internal fun <T> parser(build: Grammar.() -> Parser<T>) = Grammar.Declaration(build)
