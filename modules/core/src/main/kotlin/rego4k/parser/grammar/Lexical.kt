package rego4k.parser.grammar

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.str
import rego4k.optins.Rego4kVolatile

// The lexical level: whitespace, comments, tokens, keywords and identifiers.

/** Whitespace and comments on the same line. This never includes a newline. */
@Rego4kVolatile val Grammar.lineSpace: Parser<Unit> by parser { spaceParser(newlines = false) }

/** Any whitespace and comments, including newlines. */
@Rego4kVolatile val Grammar.space: Parser<Unit> by parser { spaceParser(newlines = true) }

/** Whitespace and comments. The parser keeps each comment in [Grammar.comments]. */
private fun Grammar.spaceParser(newlines: Boolean): Parser<Unit> = Parser { input ->
    var i = input.offset
    val s = input.value
    while (i < s.length) {
        val c = s[i]
        if (c == ' ' || c == '\t' || c == '\r' || (newlines && c == '\n')) i++
        else if (c == '#') {
            val start = i
            while (i < s.length && s[i] != '\n') i++
            comments[start] = i
        } else break
    }
    Output(Unit, input.copy(offset = i))
}

/** The text [s]. If it is not there, the error message says that the parser expected it. */
@Rego4kVolatile fun Grammar.token(s: String): Parser<String> {
    val p = str(s)
    return Parser { input -> p.parse(input) ?: fail(input, "'$s'") }
}

/**
 * The keyword [word], with no identifier character after it.
 * At the start of an expression or a rule head, a word before `.identifier` or `[` is not a keyword, but the head of a
 * ref (`not.foo` and `not["foo"]`, see [identifier]).
 */
@Rego4kVolatile fun Grammar.keyword(word: String): Parser<String> = Parser { input ->
    val s = input.value
    val end = input.offset + word.length
    if (s.startsWith(word, input.offset) && (end >= s.length || !isIdentPart(s[end])) && !(refSuffixAt(s, end) && isKeywordRefStart(input.offset)))
        Output(word, input.copy(offset = end))
    else fail(input, "'$word'")
}

/** True if a suffix that makes a keyword the head of a ref starts at [i]: `.identifier` or `[`. */
private fun refSuffixAt(s: String, i: Int) = (i + 1 < s.length && s[i] == '.' && isIdentStart(s[i + 1])) || s.getOrNull(i) == '['

@Rego4kVolatile fun Grammar.isReserved(name: String) = name in KEYWORDS || (logicOps && (name == "and" || name == "or"))

/** Any word, keywords included. Refs, packages and imports allow keywords after a `.`. */
@Rego4kVolatile val Grammar.anyWord: Parser<String> by parser {
    Parser { input ->
        val end = wordEnd(input.value, input.offset) ?: return@Parser fail(input, "identifier")
        Output(input.value.substring(input.offset, end), input.copy(offset = end))
    }
}

/** The key after the `.` of a ref: any word. If no word comes there, OPA's note is `expected identifier`. */
@Rego4kVolatile val Grammar.dotKey: Parser<String> by parser {
    Parser { input -> anyWord.parse(input) ?: null.also { note(input.offset, "expected identifier") } }
}

/** The `]` after the key of a ref. If another token comes there, OPA's note is `expected [`: OPA names the other bracket. */
@Rego4kVolatile val Grammar.keyEnd: Parser<String> by parser {
    val end = token("]")
    Parser { input -> end.parse(input) ?: null.also { note(input.offset, "expected [") } }
}

/**
 * A name that is not a reserved word. As in OPA:
 * - `contains` is a keyword only in a rule head. Thus it is a name here. The rule parsers reject a rule with the name `contains`.
 * - A keyword can start a ref at the start of an expression or a rule head (`not.foo`, `if["a"]`), but not in other places.
 * - `and(` and `or(` are calls of the builtins `and` and `or`, even if the module enables the keywords `and` and `or`.
 */
@Rego4kVolatile val Grammar.identifier: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        val end = wordEnd(s, input.offset) ?: return@Parser fail(input, "identifier")
        val name = s.substring(input.offset, end)
        val keywordRef = refSuffixAt(s, end) && isKeywordRefStart(input.offset)
        val logicCall = (name == "and" || name == "or") && s.getOrNull(end) == '('
        if (isReserved(name) && name != "contains" && !keywordRef && !logicCall) fail(input, "identifier")
        else Output(name, input.copy(offset = end))
    }
}

/** The end of the word that starts at [start], or null if no word starts there. */
private fun wordEnd(s: String, start: Int): Int? {
    if (start >= s.length || !isIdentStart(s[start])) return null
    var i = start + 1
    while (i < s.length && isIdentPart(s[i])) i++
    return i
}

/** Reads the escape sequence after a `\` at [i] into [sb]. Returns the offset after the sequence. */
@Rego4kVolatile fun Grammar.readEscape(s: String, i: Int, sb: StringBuilder): Int {
    when (val c = s[i]) {
        '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
        'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n')
        'r' -> sb.append('\r'); 't' -> sb.append('\t')
        'u' -> return try {
            rego4k.encodings.JsonReader.readUnicodeEscape(s, i + 1, sb)
        } catch (e: rego4k.encodings.JsonReader.JsonError) {
            throw error(i, "invalid unicode escape")
        }
        else -> throw error(i, "illegal escape sequence '\\$c'")
    }
    return i + 1
}

/**
 * Zero or more [item]s with commas between them, before the token [end]. A comma after the last item is allowed.
 * If a token that is not a comma or [end] comes after an item, the note of OPA is `expected "," or "]"`. After the first
 * item, OPA's note can be a different [firstNote], for example `non-terminated set`.
 */
@Rego4kVolatile fun <T> Grammar.commaList(item: Parser<T>, end: String, firstNote: String = "expected \",\" or \"$end\""): Parser<List<T>> = Parser { input ->
    val out = mutableListOf<T>()
    val first = item.parse(input) ?: return@Parser Output(out, input)
    out += first.payload
    var cur = first.nextInput
    while (true) {
        val comma = inOrder(space, char(','), space).parse(cur)
        if (comma == null) {
            val at = space.parse(cur)!!.nextInput.offset
            if (!src.startsWith(end, at)) note(at, if (out.size == 1) firstNote else "expected \",\" or \"$end\"")
            break
        }
        val next = item.parse(comma.nextInput)
        if (next == null) { cur = comma.nextInput; break }
        out += next.payload
        cur = next.nextInput
    }
    Output(out, cur)
}
