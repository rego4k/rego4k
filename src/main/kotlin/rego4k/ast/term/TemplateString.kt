package rego4k.ast.term

/**
 * A template string: literal text with `{...}` placeholders that are evaluated and spliced in.
 *
 * ```rego
 * $"hello {input.name}!"           # parts: ["hello ", Ref(input.name), "!"]
 * $`raw {x} \n stays as written`    # backquoted: a raw template
 * $"\{not a placeholder}"          # `\{` is a literal brace
 * $"{f(x) with input as {}}"       # a placeholder with `with`: that part is an Expr
 * ```
 * [parts] are literal Strings, Terms, or [rego4k.ast.Expr]s (a term with `with` modifiers).
 */
data class TemplateString(val parts: List<Any /* String | Term | Expr */>) : Term
