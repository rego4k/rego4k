package rego4k.ast.terms

import rego4k.ast.sources.Location

import rego4k.ast.Expr

/**
 * A template string. It has literal text and `{...}` placeholders.
 * The evaluator evaluates each placeholder and puts the result into the text.
 *
 * ```rego
 * $"hello {input.name}!"           # TemplateString(["hello ", input.name, "!"])
 * $`raw {x} \n kept`         # TemplateString(["raw ", x, " \n kept"]): backquoted, a raw template (\n is not an escape)
 * $"\{not a placeholder}"           # TemplateString(["{not a placeholder}"]): `\{` is a literal brace
 * $"{f(x) with input as {}}"       # TemplateString([Expr(TermExpr(f(x)), with = [With(input, ObjectTerm([]))])])
 * ```
 * Each item of [parts] is a literal String, a Term or an [rego4k.ast.Expr].
 * An [rego4k.ast.Expr] item is a placeholder with `with` modifiers.
 */
data class TemplateString(val parts: List<Any /* String | Term | Expr */>, override val location: Location? = null) : Term {
    override fun equals(other: Any?) = other is TemplateString && other.parts == parts
    override fun hashCode() = parts.hashCode()
}
