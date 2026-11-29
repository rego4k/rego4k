package rego4k.ast.term

/**
 * A Rego term: anything that can appear as an operand, from a literal to a comprehension.
 *
 * ```rego
 * 1, "a", true, null           # Scalar(Num(1)), Scalar(Str("a")), Scalar(Bool.TRUE), Scalar(Null)
 * x, _                         # Var("x"), Var("$_0")
 * input.user.roles[0]          # Ref(Var("input"), [Scalar("user"), Scalar("roles"), Scalar(0)])
 * [1, x], {1, x}, {"k": x}     # ArrayTerm([1, x]), SetTerm([1, x]), ObjectTerm([("k", x)])
 * [x | some x in xs]           # ArrayCompr(head = x, body = [SomeIn(value = x, collection = xs)])
 * count(xs), a + b             # Call(Ref(count), [xs]), Call(Ref(plus), [a, b])
 * $"hello {input.name}"        # TemplateString(["hello ", input.name])
 * ```
 *
 * In the `#` comments the AST is abbreviated: variables and literals are written as in Rego (`x`, `"a"`, `1`),
 * refs too (`input.user` is `Ref(input, ["user"])`), calls as `op(args)` by operator name (`a + b` is
 * `plus(a, b)`), and every other node by its class.
 */
sealed interface Term
