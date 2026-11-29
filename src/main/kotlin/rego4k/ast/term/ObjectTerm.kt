package rego4k.ast.term

data class ObjectTerm(val entries: List<Pair<Term, Term>>) : Term
