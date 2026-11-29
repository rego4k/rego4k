package rego4k.ast.term

/**
 * A template string: literal text with `{...}` placeholders that are evaluated and spliced in.
 *
 * ```rego
 * $"hello {input.name}!"           # TemplateString(["hello ", input.name, "!"])
 * $`raw {x} \n kept`         # TemplateString(["raw ", x, " \n kept"]): backquoted, a raw template (\n is not an escape)
 * $"\{not a placeholder}"           # TemplateString(["{not a placeholder}"]): `\{` is a literal brace
 * $"{f(x) with input as {}}"       # TemplateString([Expr(TermExpr(f(x)), with = [With(input, ObjectTerm([]))])])
 * ```
 * [parts] are literal Strings, Terms, or [rego4k.ast.Expr]s (a placeholder with `with` modifiers).
 */
data class TemplateString(val parts: List<Any /* String | Term | Expr */>) : Term
