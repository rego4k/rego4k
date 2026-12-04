package rego4k.debugger.colours

import rego4k.Rego
import rego4k.ast.sources.Location
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Field
import rego4k.debugger.models.Language
import rego4k.debugger.models.Span
import rego4k.debugger.models.TokenClass
import rego4k.encodings.JsonReader
import rego4k.errors.RegoException
import rego4k.parser.grammar.RegoTokenKind
import rego4k.parser.grammar.RegoTokens
import rego4k.optins.Rego4kVolatile

/**
 * The coloured texts of the editors. The tokens come from the scanner of rego4k (`RegoTokens`) for Rego, and from
 * [jsonTokens] for JSON. The server colours the text of the first page and of a replay. At each key, the browser colours
 * the text with a port of the same scanners (`components/rego-editor.js`). The parse errors come from the parser of [rego], with OPA's messages, and mark the token at
 * their position.
 */
@Rego4kVolatile class Colours(private val rego: Rego) {
    /** The coloured [text] of the module [name], with its parse errors. */
    fun module(name: String, text: String, readOnly: Boolean): EditorText =
        rego(Field.EDITOR, text, readOnly, errors { rego.parser.parseModule(text, name) })

    /** The coloured query [text], with its parse errors. */
    fun query(text: String, readOnly: Boolean): EditorText =
        rego(Field.QUERY, text, readOnly, errors { rego.parser.parseQuery(text) })

    /** The coloured JSON [text] of the [field] (the input or a data file) with the [name], and the error if it is not JSON. */
    fun json(field: Field, name: String, text: String, readOnly: Boolean): EditorText {
        val error = try {
            if (text.isNotBlank()) JsonReader.parse(text)
            null
        } catch (e: JsonReader.JsonError) {
            "$name is not JSON: ${e.message}"
        }
        return EditorText(field, Language.JSON, text, jsonSpans(text), listOfNotNull(error), emptyMap(), readOnly)
    }

    /** The [text] of the [field] with no colours and no errors, for example a description in Markdown. */
    fun text(field: Field, text: String, readOnly: Boolean): EditorText =
        EditorText(field, Language.TEXT, text, spans(text, emptyList(), emptyMap()), emptyList(), emptyMap(), readOnly)

    private fun rego(field: Field, text: String, readOnly: Boolean, errors: List<RegoException>): EditorText {
        val tokens = regoTokens(text)
        // The first error at an offset marks it.
        val marks = errors.mapNotNull { e -> e.location?.let { offset(text, it) to e.fullMessage } }.distinctBy { it.first }.toMap()
        return EditorText(field, Language.REGO, text, spans(text, tokens, marks), errors.map { it.fullMessage }, marks, readOnly)
    }
}

/**
 * The coloured lines of the Rego [text], with no errors: one list of spans for each line. A token on more than one line,
 * for example a raw string, has a span on each of its lines. The code view of a replay shows these lines.
 */
@Rego4kVolatile fun regoLines(text: String): List<List<Span>> = lines(text, regoTokens(text))

/** The coloured spans of the JSON [text], with no errors, for example a JSON document that a page shows as text. */
@Rego4kVolatile fun jsonSpans(text: String): List<Span> = spans(text, jsonTokens(text), emptyMap())

/** The coloured lines of the JSON [text], with no errors, as [regoLines] gives them for Rego. */
@Rego4kVolatile fun jsonLines(text: String): List<List<Span>> = lines(text, jsonTokens(text))

private fun lines(text: String, tokens: List<Token>): List<List<Span>> {
    val lines = mutableListOf(ArrayList<Span>())
    for (span in spans(text, tokens, emptyMap())) {
        span.text.split("\n").forEachIndexed { i, part ->
            if (i > 0) lines += ArrayList<Span>()
            if (part.isNotEmpty()) lines.last() += Span(part, span.token, null)
        }
    }
    return lines
}

/** The tokens of the Rego [text], from the scanner of rego4k. */
private fun regoTokens(text: String) = RegoTokens.of(text).map { Token(tokenClass(it.kind), it.start, it.end) }

/** A token of the class [kind], from [start] (inclusive) to [end] (exclusive). The text between tokens has no class. */
@Rego4kVolatile class Token(val kind: TokenClass?, val start: Int, val end: Int)

/** The errors of [parse]: none if it parses. */
private fun errors(parse: () -> Unit): List<RegoException> = try {
    parse()
    emptyList()
} catch (e: RegoException) {
    e.errors
}

/**
 * The spans of the [text]: each token, and the text between the tokens with no class. A span that holds the offset of
 * an error of [marks] has the error. A mark at the end of a line or of the text cannot show on a newline, so it is a
 * space at that place. The space comes after the last character of its line, so the other characters stay in their
 * places under the text of the editor.
 */
private fun spans(text: String, tokens: List<Token>, marks: Map<Int, String>): List<Span> {
    val pieces = ArrayList<Token>()
    var i = 0
    for (token in tokens) {
        if (token.start > i) pieces += Token(null, i, token.start)
        pieces += token
        i = token.end
    }
    if (i < text.length) pieces += Token(null, i, text.length)
    val (lineEnds, inLines) = marks.entries.partition { it.key >= text.length || text[it.key] == '\n' }
    fun mark(start: Int, end: Int) = inLines.firstOrNull { it.key in start until end }?.value
    val spans = ArrayList<Span>()
    for (piece in pieces) {
        var start = piece.start
        for ((at, error) in lineEnds.filter { it.key in piece.start until piece.end }.sortedBy { it.key }) {
            if (at > start) spans += Span(text.substring(start, at), piece.kind, mark(start, at))
            spans += Span(" ", null, error)
            start = at
        }
        spans += Span(text.substring(start, piece.end), piece.kind, mark(start, piece.end))
    }
    lineEnds.firstOrNull { it.key >= text.length }?.let { spans += Span(" ", null, it.value) }
    return spans
}

/** The offset in [text] of the row and the column of [location], both from 1. The column 0, for example of an error in an empty module, is the start of the row. */
private fun offset(text: String, location: Location): Int {
    var offset = 0
    repeat(location.row - 1) { offset = text.indexOf('\n', offset).let { if (it < 0) text.length else it + 1 } }
    return (offset + location.col - 1).coerceIn(0, text.length)
}

private fun tokenClass(kind: RegoTokenKind) = when (kind) {
    RegoTokenKind.KEYWORD -> TokenClass.KEYWORD
    RegoTokenKind.STRING -> TokenClass.STRING
    RegoTokenKind.NUMBER -> TokenClass.NUMBER
    RegoTokenKind.COMMENT -> TokenClass.COMMENT
    RegoTokenKind.VAR -> TokenClass.VAR
    RegoTokenKind.OPERATOR -> TokenClass.OPERATOR
    RegoTokenKind.PUNCTUATION -> TokenClass.PUNCTUATION
    RegoTokenKind.ILLEGAL -> TokenClass.ILLEGAL
}
