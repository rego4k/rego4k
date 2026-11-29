package rego4k.ast

/** `$"... {expr} ..."`; parts are literal strings, terms, or [Expr]s (a term with `with` modifiers). */
data class TemplateString(val parts: List<Any /* String | Term */>) : Term
