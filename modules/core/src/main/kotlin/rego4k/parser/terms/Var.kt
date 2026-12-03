package rego4k.parser.terms

import parser4k.Parser
import parser4k.map
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.parser
import rego4k.optins.Rego4kVolatile

/** A variable. Each `_` becomes a new wildcard variable. */
@Rego4kVolatile val Grammar.variable: Parser<Term> by parser { located(identifier.map { if (it == "_") newWildcard() else Var(it) }) }
