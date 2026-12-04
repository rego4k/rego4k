package rego4k.parser.grammar

import parser4k.Input
import parser4k.Output
import parser4k.OutputCache
import parser4k.Parser
import parser4k.inOrder
import rego4k.errors.ParserErrorDetail
import rego4k.errors.RegoException
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.at
import java.nio.CharBuffer
import java.util.IdentityHashMap
import kotlin.reflect.KProperty
import rego4k.ast.sources.Comment
import rego4k.ast.sources.Location
import rego4k.optins.Rego4kVolatile
import rego4k.values.Str

/**
 * One parse of one source text: the state of the parse, and the parsers of the grammar.
 *
 * Each parser is an extension property on this class, in the file of the AST class that it parses.
 * Declare a parser with [parser]. The grammar builds each parser one time, when the parse first uses it.
 * Thus a parser can refer to a parser in a different file, and the order of declarations has no effect.
 * If two parsers refer to each other when they are built, use `ref { }` for one of the references.
 */
@Rego4kVolatile class Grammar(val file: String, private val source: String) {
    /**
     * The first token of OPA's scanner with a null character, a byte-order mark or a byte that is not UTF-8, and the errors
     * of the scanner for it. A byte-order mark can start the source text. OPA's parser reads the token as an illegal token,
     * after the errors. A lone surrogate is a byte that is not UTF-8 (see `Str.escapedText`).
     */
    private val illegalToken: Pair<Int, List<String>>? = (0 until source.length)
        .firstOrNull { scannerCharacterError(it) != null }
        ?.let { scannedToken(source, it) }
        ?.let { token ->
            // The scanner reads the characters after the first character of a token, and the character after the token.
            val read = (if (token.first == 0) 0 else token.first + 1)..minOf(token.last + 1, source.length - 1)
            token.first to read.mapNotNull(::scannerCharacterError)
        }

    /** The error of OPA's scanner when it reads the character at [i] of the source: an illegal character or byte. */
    private fun scannerCharacterError(i: Int): String? {
        val c = source[i]
        return when {
            c == '\u0000' -> "illegal null character"
            c == '\uFEFF' && i > 0 -> "illegal byte-order mark"
            c.isHighSurrogate() && source.getOrNull(i + 1)?.isLowSurrogate() != true -> "illegal utf-8 character"
            c.isLowSurrogate() && source.getOrNull(i - 1)?.isHighSurrogate() != true -> "illegal utf-8 character"
            else -> null
        }
    }

    /** The source text that the parsers read. No parser reads the first character of the [illegalToken]. */
    val src: String = illegalToken?.let { (start, _) -> source.replaceRange(start, start + 1, "\u0000") } ?: source

    private val parsers = IdentityHashMap<Declaration<*>, Parser<*>>()

    /** Each parser of the grammar is one level of this nesting. Thus deeply nested source text does not overflow the stack. */
    private val nesting = Nesting()

    /**
     * The furthest offset where a parser failed, and what it expected there. The error message uses them.
     * If a parser failed there with OPA's message ([failWith]), the error has that message.
     */
    var furthest = 0
        private set
    private var furthestExpected = ""
    private var furthestMessage: String? = null

    /**
     * OPA's notes for the error at [furthest], in the order of OPA's errors. OPA gives an error for each note, for example
     * `unexpected q token: expected "," or "]"`. A parser that finds an unexpected token after a complete part adds a
     * note with [note]. A parser that fails because a part of it failed adds a note with [noted].
     */
    private val notes = LinkedHashSet<Note>()

    /** A note of OPA for the error at [furthest]: its [text], after `unexpected <token>: `, or the [whole] message. */
    private data class Note(val text: String, val whole: Boolean)

    /** True if the first of the [notes] comes from [noted]. Then OPA's first error is for the part that failed, without a note. */
    private var firstNoteFromPart = false

    /**
     * True if a complete part ends at [furthest], and OPA's parse already has an error there (see [partEnded]).
     * Then no part failed at [furthest], and OPA adds no error for the part.
     */
    private var partEndedAtError = false

    /**
     * True if the parse has an error at [furthest], even if the parse continues. OPA's parser records the error of a part,
     * but the construct that holds the part can continue at the token of the error. Then [furthest] stays, and the
     * constructs that fail at the token add their notes. [keepError] sets this value.
     */
    var errorKept = false
        private set

    /**
     * True if OPA's scanner gives an error for the token at [offset], also for the [illegalToken]. A character that no
     * token starts with is an illegal token without an error.
     */
    fun hasScannerError(offset: Int) = offset == illegalToken?.first || scannerErrors(src, offset).any { it != "illegal token" }

    /**
     * The errors that OPA's parser records without a stop, in the order of the parse: the offset and the message of each.
     * For example, OPA records "illegal ref (head cannot be number)" for `1[0]`, and its parse continues after the ref.
     * The parse error has these errors before its other errors ([parseAll]).
     */
    private var recorded = LinkedHashMap<Int, String>()

    /** Records OPA's error [message] at [offset]. The parse continues (see [recorded]). */
    fun recordError(offset: Int, message: String) {
        recorded.putIfAbsent(offset, message)
    }

    /** The number of failures at [furthest]. [noted] uses it to find if a part failed at [furthest]. */
    private var furthestFailures = 0

    /**
     * The offsets where the parser tried to read a statement of a module. After an error of OPA's scanner, OPA's parser
     * does not try to read a statement, so it gives no more errors there.
     */
    val statementStarts = HashSet<Int>()

    private var wildcards = 0

    /**
     * The output of the parsers of brackets, braces and parentheses at each offset where they ran. The grammar can read
     * the same term more than one time at the same offset, for example as the head of a comprehension and then as the
     * first item of an array. Without this cache, each level of nested brackets doubles the time of the parse.
     * A term from the cache keeps its wildcard names. OPA's parser also gives a term that it reads again the same names.
     */
    val enclosedTerms = OutputCache<Term>()

    /**
     * The comments of the source text: the offset of each `#`, mapped to the offset after the comment.
     * A comment is a `#` that the whitespace parsers read, so a `#` in a string is not a comment.
     */
    val comments = sortedMapOf<Int, Int>()

    /**
     * The [comments] as [Comment]s, in the order of the source. As in OPA, the text of a comment does not include the
     * carriage returns at its end, but it keeps one character: `#\r\r` has the text `\r`, and `#\r` has an empty text.
     */
    fun commentList(): List<Comment> = comments.map { (start, end) ->
        val text = src.substring(start + 1, end)
        Comment(location(start, end), if (text == "\r") "" else text.take(maxOf(text.trimEnd('\r').length, 1)))
    }

    /** `import future.keywords.and|or|not` or `import rego.v2` sets this value. It enables the grammar of `and` and `or`. */
    var logicOps = false

    /** An import that enables `not { ... }` sets this value (see [rego4k.ast.Import.enablesNotBodies]). */
    var notBodies = false

    /**
     * The offset of the expression or the rule head that the parser reads now. As in OPA, a keyword can start a ref only
     * at this offset. For example, `not.foo` is a ref at the start of an expression or a rule head, and a parse error
     * in `x == not.foo`. [atKeywordRefStart] sets this value.
     */
    private var keywordRefStart = -1

    /** True if a keyword can start a ref at [offset] (see [keywordRefStart]). */
    fun isKeywordRefStart(offset: Int) = offset == keywordRefStart

    /** Parses [input] with [parser]. A keyword can start a ref at the offset of [input] (see [keywordRefStart]). */
    fun <T> atKeywordRefStart(parser: Parser<T>, input: Input): Output<T>? {
        val outer = keywordRefStart
        keywordRefStart = input.offset
        try {
            return parser.parse(input)
        } finally {
            keywordRefStart = outer
        }
    }

    private val lineStarts: IntArray by lazy {
        val starts = mutableListOf(0)
        source.forEachIndexed { i, c -> if (c == '\n') starts += i + 1 }
        starts.toIntArray()
    }

    /** The location of the source text from [start] to [end], with the text. */
    fun location(start: Int, end: Int): Location = location(start).copy(text = CharBuffer.wrap(src, start, end))

    /** [parser] with the location of each term that it reads (see [Term.location]). */
    fun located(parser: Parser<Term>): Parser<Term> = Parser { input ->
        parser.parse(input)?.let { Output(it.payload.at(location(input.offset, it.nextInput.offset)), it.nextInput) }
    }

    /** True if the source has a character outside the Basic Multilingual Plane. Then a column is not a count of chars. */
    private val surrogates: Boolean by lazy { source.any(Char::isSurrogate) }

    /** The offset of [location] in the source text. */
    fun offset(location: Location): Int = lineStarts[location.row - 1].let { start ->
        if (surrogates) src.offsetByCodePoints(start, location.col - 1) else start + location.col - 1
    }

    /** The location of [offset]. As in OPA, the column counts the code points (runes) of the row, not the chars. */
    fun location(offset: Int): Location {
        var idx = lineStarts.binarySearch(offset)
        if (idx < 0) idx = -idx - 2
        val start = lineStarts[idx]
        return Location(file, idx + 1, (if (surrogates) src.codePointCount(start, offset) else offset - start) + 1)
    }

    /** Records a failure at [input] for the error message, and returns no output. */
    fun fail(input: Input, expected: String): Output<Nothing>? {
        reach(input.offset)
        if (input.offset == furthest && furthestMessage == null) furthestExpected = expected
        return null
    }

    /** Makes [offset] the [furthest] offset if it is further, and counts a failure there. */
    private fun reach(offset: Int) {
        advance(offset)
        if (offset == furthest) furthestFailures++
    }

    /** Makes [offset] the [furthest] offset if it is further. */
    private fun advance(offset: Int) {
        if (offset > furthest && !errorKept) {
            furthest = offset
            furthestMessage = null
            furthestExpected = ""
            notes.clear()
            partEndedAtError = false
        }
    }

    /**
     * Records that a complete part ends before the token at [offset], which has an error of OPA's scanner. OPA's construct
     * then stops without an error, for example a body: it gives the note `expected \n or ; or }` only for the first error.
     */
    fun partEnded(offset: Int) {
        advance(offset)
        if (offset == furthest) partEndedAtError = true
    }

    /**
     * Keeps the error at [furthest] (see [errorKept]), if a part that starts at [start] failed there. Returns the input at
     * the error, where the parse continues, or null if the part did not fail at [furthest].
     * For example, OPA reads `x + ]` as `x`, with the error of the operand at `]`, and continues at `]`.
     */
    fun keepError(start: Int): Input? {
        if (furthest < start) return null
        errorKept = true
        return Input(src, furthest)
    }

    /** Records OPA's [note] for an unexpected token at [offset], which comes after a complete part. */
    fun note(offset: Int, note: String) {
        reach(offset)
        if (offset == furthest) {
            if (notes.isEmpty()) firstNoteFromPart = false
            notes += Note(note, whole = false)
        }
    }

    /**
     * Records OPA's error [message] at [offset], after the error of a part that failed there. OPA gives the message
     * without the token, for example "expected path" after the error of the path of an import.
     */
    fun noteError(offset: Int, message: String) {
        reach(offset)
        if (offset == furthest) notes += Note(message, whole = true)
    }

    /**
     * The result of [parse]. If it is null, the parse forgets the failures of [parse], as OPA's parser does after it tries
     * a form of the source text and the form does not fit. If [termsFailed] is true after [parse], the parse also forgets
     * the [enclosedTerms] that [parse] read, because an output from the cache does not record the failures of its parse again.
     * Then, as in OPA, the next `_` gets the name that it had before [parse].
     */
    fun <T> speculative(termsFailed: () -> Boolean = { true }, parse: () -> T?): T? {
        val saved = Failure(furthest, furthestExpected, furthestMessage, notes.toList(), firstNoteFromPart, partEndedAtError, errorKept, LinkedHashMap(recorded))
        val savedWildcards = wildcards
        return parse() ?: null.also {
            if (termsFailed()) {
                enclosedTerms.clear()
                wildcards = savedWildcards
            }
            furthest = saved.offset
            furthestExpected = saved.expected
            furthestMessage = saved.message
            notes.clear()
            notes += saved.notes
            firstNoteFromPart = saved.firstNoteFromPart
            partEndedAtError = saved.partEnded
            errorKept = saved.kept
            recorded = saved.recorded
        }
    }

    /** The record of the furthest failure, which [speculative] restores. */
    private class Failure(
        val offset: Int,
        val expected: String,
        val message: String?,
        val notes: List<Note>,
        val firstNoteFromPart: Boolean,
        val partEnded: Boolean,
        val kept: Boolean,
        val recorded: LinkedHashMap<Int, String>,
    )

    /**
     * The result of [parse], and the offset of its furthest failure if it is the [furthest] failure of the parse, or else null.
     */
    fun <T> failuresOf(parse: () -> T?): Pair<T?, Int?> {
        val failures = furthestFailures
        val out = parse()
        return out to furthest.takeIf { furthestFailures != failures }
    }

    /** [parser], with OPA's [note] for its failure if a part of it failed at the [furthest] offset. */
    fun <T> noted(parser: Parser<T>, note: String): Parser<T> = Parser { input ->
        val failures = furthestFailures
        parser.parse(input) ?: null.also {
            if (furthestFailures != failures && furthest >= input.offset) {
                if (notes.isEmpty()) firstNoteFromPart = true
                notes += Note(note, whole = false)
            }
        }
    }

    /**
     * Records a failure at [offset] with OPA's [message], and returns no output. If no parser goes further, the parse error
     * has this message. A different parser can still read the text, so the parser does not throw the error at once.
     */
    fun failWith(offset: Int, message: String): Output<Nothing>? {
        reach(offset)
        if (offset == furthest) furthestMessage = message
        return null
    }

    /** A new name for `_`. Each `_` is a different variable: `$_0`, `$_1`, ... */
    fun newWildcard() = Var("\$_${wildcards++}")

    /**
     * Parses all of the source text with [parser]. Whitespace and comments can come before and after it.
     * As in OPA, a byte-order mark can start the text. A null character, or a byte-order mark at a different place, makes
     * the token that OPA's scanner reads it in an illegal token (see [illegalToken]).
     * If the parse has [recorded] errors, the parse error starts with them, even if the parse does not fail.
     */
    fun <T> parseAll(parser: Parser<T>): T {
        val out = try {
            inOrder(space, parser, space).parse(Input(src, if (src.startsWith('﻿')) 1 else 0))
        } catch (e: RegoException) {
            throw afterRecordedErrors(e.errors)
        }
        if (out == null || out.nextInput.offset < src.length || errorKept) {
            throw afterRecordedErrors(failure(if (errorKept) furthest else maxOf(furthest, out?.nextInput?.offset ?: 0)).errors)
        }
        if (recorded.isNotEmpty()) throw afterRecordedErrors(emptyList())
        val (_, result, _) = out.payload
        return result
    }

    /** The [recorded] errors, and then the [errors], as one exception. One of them must have an error. */
    private fun afterRecordedErrors(errors: List<RegoException>): RegoException {
        val all = recorded.map { (offset, message) -> error(offset, message) } + errors
        return all.first().with(all.drop(1))
    }

    /** OPA's first error of a part that failed: the first error of [failure] at [furthest]. */
    fun firstError(): RegoException = failure(furthest).with(emptyList())

    /** OPA's errors for a parse that fails at [at], as one exception. */
    private fun failure(at: Int): RegoException {
        val notes = if (at == furthest) notes.toList() else emptyList()
        // OPA gives an error for the part that failed, unless a note is for it, and an error for each note.
        val partFailed = (notes.isEmpty() && !partEndedAtError) || firstNoteFromPart
        val scanner = if (at == illegalToken?.first) illegalToken.second else scannerErrors(src, at)
        scanner.takeIf { it.isNotEmpty() }?.let { scannerMessages ->
            // After an error of OPA's scanner, the token is illegal. Each error of the parser is "illegal token".
            // A character that no token starts with is an illegal token without an error of the scanner.
            val parserErrors = if (at in statementStarts && !errorKept) emptyList()
                else listOfNotNull("illegal token".takeIf { partFailed }) + notes.map { if (it.whole) it.text else "illegal token" }
            val messages = scannerMessages.filter { it != "illegal token" } + parserErrors
            return errors(at, messages.ifEmpty { listOf("illegal token") })
        }
        furthestMessage?.takeIf { at == furthest }?.let { return error(at, it) }
        // After a `.`, OPA's scanner reads whitespace as a token.
        val token = if (src.getOrNull(at)?.isWhitespace() == true && src.getOrNull(at - 1) == '.') "whitespace token"
            else if (src.substring(at).isBlank()) "eof token" else tokenAt(at)
            ?: return error(at, "unexpected input near '${src.substring(at).takeWhile { it != '\n' }.take(30)}' (expected $furthestExpected)")
        return errors(if (token == "eof token") src.length else at, listOfNotNull("unexpected $token".takeIf { partFailed }) + notes.map { if (it.whole) it.text else "unexpected $token: ${it.text}" })
    }

    /** The parse errors with the [messages], all at [offset], as one exception. */
    private fun errors(offset: Int, messages: List<String>): RegoException {
        val errors = messages.map { error(offset, it) }
        return errors.first().with(errors.drop(1))
    }

    /**
     * A parse error at [offset], as OPA's parser gives it. Its details are the line of the source, and a `^` below the error.
     * As in OPA, the `^` is below the last character at or before [offset] that is not whitespace.
     */
    fun error(offset: Int, message: String): RegoException {
        val bytes = sourceBytes
        if (bytes.isEmpty()) return RegoException.parse(location(offset), message)
        var at = minOf(Str.ofEscapedText(source.substring(0, minOf(offset, source.length))).bytes().size, bytes.size - 1)
        while (at > 0 && isGoSpace(bytes[at])) at--
        var begin = at
        while (begin > 0 && !isNewline(bytes[begin])) begin--
        if (isNewline(bytes[begin])) begin++
        var end = at
        while (end < bytes.size && !isNewline(bytes[end])) end++
        begin = minOf(begin, end)
        return RegoException.parse(errorLocation(offset), message, ParserErrorDetail(Str(bytes.copyOfRange(begin, end)).value, at - begin))
    }

    /** The bytes of the source text, as OPA's parser reads them. Each lone surrogate is a byte that is not UTF-8. */
    private val sourceBytes: ByteArray by lazy { Str.ofEscapedText(source).bytes() }

    /**
     * The location of an error at [offset]. As in OPA's scanner, the end of the source is in the column of the last character
     * of the last line, or in column 0 after a newline. A newline is in column 0 of the next row.
     */
    private fun errorLocation(offset: Int): Location = when {
        offset >= src.length -> location(src.length).let { it.copy(col = it.col - 1) }
        source[offset] == '\n' -> location(offset + 1).copy(col = 0)
        // As in OPA, the text of the location is the text of the token.
        else -> location(offset, tokenEnd(src, offset))
    }

    /** True if Go's `unicode.IsSpace` is true for the byte [b]. OPA reads each byte of the source as a rune here. */
    private fun isGoSpace(b: Byte) = b.toInt().and(0xFF).let { it == ' '.code || it in 0x09..0x0D || it == 0x85 || it == 0xA0 }

    private fun isNewline(b: Byte) = b == '\n'.code.toByte() || b == '\r'.code.toByte()

    /** A parser of the grammar. See [parser]. Each parser is one level of the [nesting]. */
    class Declaration<T>(private val build: Grammar.() -> Parser<T>) {
        @Suppress("UNCHECKED_CAST")
        operator fun getValue(grammar: Grammar, property: KProperty<*>): Parser<T> =
            grammar.parsers.getOrPut(this) { grammar.nesting.nested(grammar.build()) } as Parser<T>
    }
}

/** Declares a parser of the grammar: `val Grammar.every: Parser<ExprKind> by parser { ... }`. */
@Rego4kVolatile fun <T> parser(build: Grammar.() -> Parser<T>) = Grammar.Declaration(build)
