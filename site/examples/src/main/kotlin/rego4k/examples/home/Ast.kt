package rego4k.examples.home

import rego4k.ast.Expr
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.values.Str

/** The query of the home page: an expression of a rule body. */
val someInQuery = """
    # example home-some-in
    some role in input.user.roles
    # example end
""".trimIndent()

/** The expression of [someInQuery] as the parser gives it, without its location. */
val someInExpr =
    // example home-ast
    Expr(
        SomeIn(
            key = null,
            value = Var("role"),
            collection = Ref(
                head = Var("input"),
                path = listOf(
                    Scalar(Str("user")),
                    Scalar(Str("roles")),
                ),
            ),
        ),
    )
    // example end
