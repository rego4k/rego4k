package rego4k.ast

data class ObjectTerm(val entries: List<Pair<Term, Term>>) : Term
