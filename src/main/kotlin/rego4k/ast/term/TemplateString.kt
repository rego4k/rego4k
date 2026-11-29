package rego4k.ast.term

/** `$"... {expr} ..."`; parts are literal strings, terms, or [Expr]s (a term with `with` modifiers). */
data class TemplateString(val parts: List<Any /* String | Term */>) : Term
