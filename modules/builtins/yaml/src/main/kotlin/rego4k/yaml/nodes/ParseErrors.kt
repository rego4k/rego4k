package rego4k.yaml.nodes

import org.snakeyaml.engine.v2.exceptions.Mark
import org.snakeyaml.engine.v2.exceptions.MarkedYamlEngineException
import org.snakeyaml.engine.v2.exceptions.ParserException
import rego4k.builtins.BuiltinException
import kotlin.jvm.optionals.getOrNull
import rego4k.optins.Rego4kVolatile

/**
 * The error of go-yaml for the snakeyaml error [e]. snakeyaml and libyaml (the C library that go-yaml ports) both
 * come from PyYAML, so they find the same problems, but they say them in other words.
 */
@Rego4kVolatile fun parseError(e: MarkedYamlEngineException): BuiltinException {
    val problem = e.problem ?: ""
    val contextMark = e.contextMark.getOrNull()
    val libyamlProblem = when {
        // libyaml has two messages for a directive name, and snakeyaml has one.
        e.context == "while scanning a directive" && problem.startsWith("expected alphabetic or numeric character") ->
            if (e.problemMark.getOrNull()?.index == contextMark?.index?.plus(1)) "could not find expected directive name"
            else "found unexpected non-alphabetical character"
        problem.startsWith("expected <block end>") ->
            if (e.context?.contains("collection") == true) "did not find expected '-' indicator" else "did not find expected key"
        else -> LIBYAML_PROBLEMS.entries.firstOrNull { problem.startsWith(it.key) }?.value ?: problem
    }
    // libyaml puts the end of the stream on a new line if the last line has no line break.
    val problemMark = e.problemMark.getOrNull()
    fun line(mark: Mark?) = mark?.let { if (problem.contains("<stream end>") && it.index == problemMark?.index && it.column > 0) it.line + 1 else it.line }
    return parseError(libyamlProblem, line(e.contextMark.getOrNull()), line(problemMark), e !is ParserException)
}

/**
 * The error with the libyaml [problem], after the line as go-yaml gives it. go-yaml uses the line of the context,
 * or if it is the first line, the line of the problem. It counts the lines from 0, but from 1 for an error of the
 * [scanner]. Thus it does not give the line of an error of the parser in the first line.
 */
@Rego4kVolatile fun parseError(problem: String, contextLine: Int?, problemLine: Int?, scanner: Boolean): BuiltinException {
    val line = contextLine?.takeIf { it != 0 } ?: problemLine ?: 0
    val where = if (line != 0) "line ${if (scanner) line + 1 else line}: " else ""
    return BuiltinException("yaml: $where$problem")
}

/** The problems of libyaml for the start of a problem of snakeyaml. */
private val LIBYAML_PROBLEMS = mapOf(
    "found character" to "found character that cannot start any token",
    "sequence entries are not allowed here" to "block sequence entries are not allowed in this context",
    "mapping keys are not allowed here" to "mapping keys are not allowed in this context",
    "mapping values are not allowed here" to "mapping values are not allowed in this context",
    "found unexpected document separator" to "found unexpected document indicator",
    "found unknown escape character" to "found unknown escape character",
    "expected escape sequence of" to "did not find expected hexdecimal number",
    "expected alphabetic or numeric character" to "did not find expected alphabetic or numeric character",
    "expected a comment or a line break" to "did not find expected comment or line break",
    "expected chomping or indentation indicators" to "did not find expected comment or line break",
    "expected indentation indicator in the range 1-9" to "found an indentation indicator equal to 0",
    "expected '>'" to "did not find the expected '>'",
    "expected ' '" to "did not find expected whitespace or line break",
    "expected URI" to "did not find expected tag URI",
    "expected ',' or ']'" to "did not find expected ',' or ']'",
    "expected ',' or '}'" to "did not find expected ',' or '}'",
    "expected the node content" to "did not find expected node content",
    "expected '<document start>'" to "did not find expected <document start>",
    "found undefined tag handle" to "found undefined tag handle",
    "found duplicate YAML directive" to "found duplicate %YAML directive",
)
