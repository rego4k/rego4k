package rego4k.yaml.nodes

import org.snakeyaml.engine.v2.scanner.Scanner
import rego4k.builtins.BuiltinException
import org.snakeyaml.engine.v2.common.ScalarStyle
import org.snakeyaml.engine.v2.tokens.DirectiveToken
import org.snakeyaml.engine.v2.tokens.ScalarToken
import org.snakeyaml.engine.v2.tokens.Token
import kotlin.jvm.optionals.getOrNull
import rego4k.optins.Rego4kVolatile

/**
 * snakeyaml's [scanner] of the YAML text [scalars], with the checks of libyaml that snakeyaml does not have:
 * - A directive must be `%YAML 1.1` or `%TAG`. snakeyaml ignores other directives, and it accepts `%YAML 1.2`.
 * - Flows and blocks can have a depth of at most 10000.
 *
 * Each scalar token has the value that libyaml reads from the text ([LibyamlScalars]).
 */
@Rego4kVolatile class LibyamlScanner(private val scanner: Scanner, private val scalars: LibyamlScalars) : Scanner by scanner {
    private var flowLevel = 0

    /** The columns of the open block collections. As in libyaml, the last column is the indentation. */
    private val indents = ArrayDeque<Int>()

    override fun next(): Token {
        val token = scanner.next()
        when (token.tokenId) {
            Token.ID.Directive -> check(token as DirectiveToken<*>)
            Token.ID.FlowSequenceStart, Token.ID.FlowMappingStart -> if (++flowLevel > MAX_DEPTH) throw depthError(token)
            Token.ID.FlowSequenceEnd, Token.ID.FlowMappingEnd -> flowLevel--
            Token.ID.BlockSequenceStart, Token.ID.BlockMappingStart -> {
                indents.addLast(token.startMark.get().column)
                if (indents.size > MAX_DEPTH) throw depthError(token)
            }
            Token.ID.BlockEnd -> indents.removeLast()
            Token.ID.Scalar -> return libyamlValue(token as ScalarToken)
            else -> {}
        }
        return token
    }

    private fun libyamlValue(token: ScalarToken): ScalarToken {
        val start = token.startMark.get()
        val value = when (token.style) {
            ScalarStyle.PLAIN -> scalars.plain(start.index, token.endMark.get().index)
            ScalarStyle.SINGLE_QUOTED, ScalarStyle.DOUBLE_QUOTED -> scalars.quoted(start.index, token.style == ScalarStyle.SINGLE_QUOTED, start.line)
            else -> scalars.block(start.index, token.style == ScalarStyle.LITERAL, indents.lastOrNull() ?: -1, start.line)
        }
        return ScalarToken(value, token.isPlain, token.style, token.startMark, token.endMark)
    }

    private fun check(directive: DirectiveToken<*>) {
        val mark = directive.startMark.getOrNull()
        when (directive.name) {
            DirectiveToken.YAML_DIRECTIVE ->
                if (directive.value.getOrNull() != listOf(1, 1)) throw parseError("found incompatible YAML document", null, mark?.line, scanner = false)
            DirectiveToken.TAG_DIRECTIVE -> {}
            else -> throw parseError("found unknown directive name", mark?.line, mark?.line, scanner = true)
        }
    }

    private fun depthError(token: Token): BuiltinException {
        val line = token.startMark.getOrNull()?.line
        return parseError("exceeded max depth of $MAX_DEPTH", line, line, scanner = true)
    }

    private companion object {
        const val MAX_DEPTH = 10000
    }
}
