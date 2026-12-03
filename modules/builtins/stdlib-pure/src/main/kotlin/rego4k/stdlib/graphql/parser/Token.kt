package rego4k.stdlib.graphql.parser

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.graphql.ast.Position
import rego4k.optins.Rego4kVolatile

/** The kinds of tokens. The text is the name that gqlparser gives in its messages. */
@Rego4kVolatile enum class TokenKind(private val text: String) {
    Invalid("<Invalid>"), EOF("<EOF>"), Bang("!"), Dollar("$"), Amp("&"), ParenL("("), ParenR(")"), Spread("..."),
    Colon(":"), Equals("="), At("@"), BracketL("["), BracketR("]"), BraceL("{"), BraceR("}"), Pipe("|"),
    Name("Name"), Int("Int"), Float("Float"), Str("String"), Block("BlockString");

    override fun toString() = text
}

/** A token. The [toString] is the text of gqlparser's messages, for example `Name "on"`. */
@Rego4kVolatile class Token(val kind: TokenKind, val value: String, val position: Position) {
    override fun toString() =
        if (value.isNotEmpty() || kind == TokenKind.Str || kind == TokenKind.Block) "$kind ${GoFmt.goQuote(value)}" else kind.toString()
}
