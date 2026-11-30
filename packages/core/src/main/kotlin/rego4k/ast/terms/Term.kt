package rego4k.ast.terms

/**
 * A Rego term. A term is anything that can be an operand, from a literal to a comprehension.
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
 * The `#` comments show the AST in a short notation:
 * - Variables and literals have the same form as in Rego, for example `x`, `"a"` and `1`.
 * - Refs also have the same form as in Rego. For example, `input.user` means `Ref(input, ["user"])`.
 * - A call has the form `op(args)`, where `op` is the operator name. For example, `a + b` is `plus(a, b)`.
 * - Each other node shows the name of its class.
 */
sealed interface Term

/** OPA's name of the kind of a term (`ast.TypeName`), for error messages. For example `number`, `var` and `arraycomprehension`. */
internal val Term.typeName: String
    get() = when (this) {
        is Scalar -> value.typeName
        is Var -> "var"
        is Ref -> "ref"
        is Call -> "call"
        is ArrayTerm -> "array"
        is ObjectTerm -> "object"
        is SetTerm -> "set"
        is ArrayCompr -> "arraycomprehension"
        is ObjectCompr -> "objectcomprehension"
        is SetCompr -> "setcomprehension"
        is TemplateString -> "templatestring"
    }
