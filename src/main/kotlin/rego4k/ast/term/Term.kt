package rego4k.ast.term

/**
 * A Rego term: anything that can appear as an operand, from a literal to a comprehension.
 *
 * ```rego
 * 1, "a", true, null           # Scalar
 * x, _                         # Var
 * input.user.roles[0]          # Ref
 * [1, x], {1, x}, {"k": x}     # ArrayTerm, SetTerm, ObjectTerm
 * [x | some x in xs]           # ArrayCompr (and SetCompr, ObjectCompr)
 * count(xs), a + b             # Call
 * $"hello {input.name}"        # TemplateString
 * ```
 */
sealed interface Term
