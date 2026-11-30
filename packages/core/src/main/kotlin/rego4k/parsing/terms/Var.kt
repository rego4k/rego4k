package rego4k.parsing.terms

import parser4k.Parser
import parser4k.map
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.parsing.Grammar
import rego4k.parsing.identifier
import rego4k.parsing.parser

/** A variable. Each `_` becomes a new wildcard variable. */
internal val Grammar.variable: Parser<Term> by parser { identifier.map { if (it == "_") newWildcard() else Var(it) } }
