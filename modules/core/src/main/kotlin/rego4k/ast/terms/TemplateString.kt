package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes

import rego4k.ast.Expr
import rego4k.optins.Rego4kVolatile
import rego4k.values.Str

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
data class TemplateString @JvmOverloads constructor(
    val parts: List<Any /* String | Term | Expr */>,
    override val location: Location? = null,
    /**
     * The location of each text part, in the order of the text parts, as OPA's parser gives it. A location starts at the
     * `$` or after the `}` before the part, and ends after the `{` or the quote after the part. It does not take part in `equals`.
     */
    val textLocations: List<Location> = emptyList(),
) : Term {
    private val hash = parts.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is TemplateString && equalNodes(this, other)
    override fun hashCode() = hash
}

/**
 * The function that OPA makes of a template string (`internal.template_string`). The checks of OPA examine its calls
 * (see [rego4k.compiler.checks.safevars.Expansion]). The evaluator evaluates a template string itself.
 */
@Rego4kVolatile val TEMPLATE_STRING = Ref(Var("internal"), listOf(Scalar(Str("template_string"))))
