package rego4k.compiler

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.optins.Rego4kVolatile

/**
 * True if this expression is a call of `print`. OPA rewrites each call of `print` before it examines and moves the
 * `with` modifiers (`rewritePrintCalls`). The rewrite makes a new expression without the modifiers. Thus OPA ignores the
 * `with` modifiers of a call of `print`, and the compiler of rego4k does the same.
 */
@Rego4kVolatile val Expr.isPrintCall: Boolean get() = ((kind as? TermExpr)?.term as? Call)?.opName == "print"
