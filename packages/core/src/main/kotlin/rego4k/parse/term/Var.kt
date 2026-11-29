package rego4k.parse.term

import parser4k.Parser
import parser4k.map
import rego4k.ast.term.Term
import rego4k.ast.term.Var
import rego4k.parse.Grammar
import rego4k.parse.identifier
import rego4k.parse.parser

/** A variable. Each `_` becomes a new wildcard variable. */
internal val Grammar.variable: Parser<Term> by parser { identifier.map { if (it == "_") newWildcard() else Var(it) } }
