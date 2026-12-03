package rego4k.formatter

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.ExprKind
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.optins.Rego4kVolatile

/** Writes a body, one expression on each line. A blank line in the source between two expressions stays. */
@Rego4kVolatile fun Layout.writeBody(body: List<Expr>, allComments: Comments): Comments {
    var comments = insertComments(allComments, loc(body[0]))
    body.forEachIndexed { i, expr ->
        if (i > 0) {
            val previous = loc(body[i - 1])
            if (loc(expr).row > previous.endRow + 1) blankLine()
        }
        startLine()
        comments = ignoringUnexpected { writeExpr(expr, comments) }
        endLine()
    }
    return comments
}

/**
 * The kind of [expr] in OPA's AST. A module without `not` bodies (see `Import.enablesNotBodies`) has a negated
 * expression for each [Not]: its kind is the kind of the expression after `not`.
 */
private fun Layout.opaKind(expr: Expr): ExprKind {
    val kind = expr.kind
    return if (kind is Not && !options.notBodies) kind.expr.kind else kind
}

/** True if [expr] is `not ...` in a module without `not` bodies (OPA's `Negated`). */
private fun Layout.isNegated(expr: Expr) = expr.kind is Not && !options.notBodies

@Rego4kVolatile fun Layout.writeExpr(expr: Expr, allComments: Comments): Comments {
    val parenTerms = parenExpr === expr
    if (parenTerms) parenExpr = null
    var comments = insertComments(allComments, loc(expr))
    if (!inline) startLine()
    if (isNegated(expr)) write("not ")
    if (parenTerms) write("(")
    comments = when (val kind = opaKind(expr)) {
        is SomeDecl, is SomeIn -> droppingComments { writeSomeDecl(kind, loc(expr), comments) }
        is Every -> droppingComments { writeEvery(kind, loc(expr), comments) }
        is Not -> droppingComments { writeNot(kind, loc(expr), comments) }
        is Logic -> droppingComments { writeLogical(expr, comments) }
        is TermExpr -> (kind.term as? Call)?.let { writeFunctionCall(it, comments) } ?: writeTerm(kind.term, comments)
        is Block -> throw FormatException("a block without not, and or or")
    }
    if (parenTerms) write(")")
    if (expr.with.isEmpty()) return comments
    var withs = expr.with
    var lastRow = exprTermsEndRow(expr)
    if (withLoc(withs[0]).row == lastRow) {
        comments = writeWith(withs[0], comments, false)
        lastRow = withLoc(withs[0]).row
        withs = withs.drop(1)
    }
    var indented = false
    try {
        for (with in withs) {
            val indent = withLoc(with).row > lastRow
            if (indent) {
                if (!indented) {
                    up()
                    indented = true
                }
                endLine()
                startLine()
                lastRow = withLoc(with).row
            }
            comments = writeWith(with, comments, indent)
        }
    } finally {
        if (indented) down()
    }
    return comments
}

/** The row on which the terms of [expr] end, before its `with` modifiers. */
private fun Layout.exprTermsEndRow(expr: Expr): Int {
    val loc = loc(expr)
    var text = loc.text
    val off = withLoc(expr.with[0]).offset - loc.offset
    if (off > 0 && off <= text.length) text = text.substring(0, off)
    text = text.trimEnd(' ', '\t', '\r', '\n')
    return loc.row + text.count { it == '\n' }
}

/** The location of [with] in OPA's AST: from the keyword `with` to the end of its value. */
@Rego4kVolatile fun Layout.withLoc(with: With): Loc {
    overrideLoc?.let { return it }
    val target = loc(with.target.head)
    val start = source.text.lastIndexOf("with", target.offset)
    val value = loc(with.value)
    return source.loc(start, value.offset + value.text.length)
}

/** True if [expr] is a set literal that is not negated. */
@Rego4kVolatile fun isSetTerm(expr: Expr): Boolean = expr.kind is TermExpr && (expr.kind as TermExpr).term is rego4k.ast.terms.SetTerm

private fun Layout.writeSomeDecl(kind: ExprKind, declLoc: Loc, allComments: Comments): Comments {
    var comments = insertComments(allComments, declLoc)
    write("some ")
    when (kind) {
        is SomeDecl -> {
            var row = declLoc.row
            kind.vars.forEachIndexed { i, v ->
                if (loc(v).row > row) {
                    endLine()
                    startLine()
                    write("\t")
                    row = loc(v).row
                } else if (i > 0) {
                    write(" ")
                }
                comments = droppingComments { writeTerm(v, comments) }
                if (i < kind.vars.lastIndex) write(",")
            }
        }
        is SomeIn -> comments = writeInOperator(false, listOfNotNull(kind.key, kind.value, kind.collection), comments)
        else -> error("not a some declaration")
    }
    return comments
}

private fun Layout.writeEvery(every: Every, loc: Loc, allComments: Comments): Comments {
    var comments = insertComments(allComments, loc)
    write("every ")
    every.key?.let {
        comments = droppingComments { writeTerm(it, comments) }
        write(", ")
    }
    comments = droppingComments { writeTerm(every.value, comments) }
    write(" in ")
    comments = droppingComments { writeTerm(every.domain, comments) }
    write(" {")
    comments = ignoringUnexpected { writeComprehensionBody('{', '}', every.body, loc, loc, comments) }
    if (every.body.size == 1 && loc(every.body[0]).row == loc.row) write(" ")
    write("}")
    return comments
}

/** Writes `not` in a module with `not` bodies: `not { ... }` for a body in braces, or `not` and one expression. */
private fun Layout.writeNot(not: Not, loc: Loc, allComments: Comments): Comments {
    var comments = insertComments(allComments, loc)
    write("not ")
    val block = not.expr.kind as? Block
    if (block != null) {
        val body = block.body
        if (isUnionExpr(body[0])) parenExpr = body[0]
        write("{")
        comments = ignoringUnexpected { writeComprehensionBody('{', '}', body, loc, loc, comments) }
        if (loc(body.last()).row == loc.row) write(" ")
        write("}")
    } else {
        val parens = notBodyNeedsParens(not.expr)
        if (parens) write("(")
        comments = ignoringUnexpected { writeExpr(not.expr, comments) }
        if (parens) write(")")
    }
    return comments
}

/** True if the one expression of an implicit `not` body needs parentheses to be read back as the same expression. */
private fun notBodyNeedsParens(expr: Expr): Boolean =
    expr.with.isNotEmpty() || expr.kind is Logic || expr.kind is Not || exprRendersBraceLead(expr)

/**
 * One operand of an `and` or `or` chain: a body in braces ([explicit]) or one expression, in parentheses if [parens].
 * [brace] is the location of the `{` of an explicit operand.
 */
private class LogicalOperand(val body: List<Expr>, val explicit: Boolean, val parens: Boolean, val brace: Loc?)

/** One operator of an `and` or `or` chain and its right operand. [lhsEndRow] is the row on which its left side ends. */
private class LogicalStep(val op: String, val rhs: LogicalOperand, var lhsEndRow: Int = 0) {
    fun breaksLine(layout: Layout): Boolean {
        val start = if (rhs.explicit) rhs.brace else rhs.body.firstOrNull()?.let { layout.loc(it) }
        return start != null && start.row > lhsEndRow
    }
}

private fun Layout.writeLogical(expr: Expr, allComments: Comments): Comments {
    val (lhs, steps) = flattenLogical(expr)
    var comments = ignoringUnexpected { writeLogicalOperand(lhs, allComments) }
    var indented = false
    try {
        for (s in steps) {
            write(" " + s.op)
            if (s.breaksLine(this)) {
                if (!indented) {
                    up()
                    indented = true
                }
                endLine()
                startLine()
            } else {
                write(" ")
            }
            comments = ignoringUnexpected { writeLogicalOperand(s.rhs, comments) }
        }
    } finally {
        if (indented) down()
    }
    return comments
}

private fun Layout.writeLogicalOperand(o: LogicalOperand, comments: Comments): Comments {
    if (!o.explicit) {
        if (o.parens) write("(")
        try {
            return writeExpr(o.body[0], comments)
        } finally {
            if (o.parens) write(")")
        }
    }
    if (o.body.isEmpty()) {
        write("{}")
        return comments
    }
    if (isUnionExpr(o.body[0])) parenExpr = o.body[0]
    write("{")
    val brace = o.brace!!
    val result = ignoringUnexpected { writeComprehensionBody('{', '}', o.body, brace, brace, comments) }
    if (loc(o.body.last()).row == brace.row) write(" ")
    write("}")
    return result
}

/** The first operand and the steps of an `and` or `or` chain. A left operand that is a chain without parentheses joins the chain. */
private fun Layout.flattenLogical(expr: Expr): Pair<LogicalOperand, List<LogicalStep>> {
    val logic = opaKind(expr) as Logic
    val op = if (logic is Logic.And) "and" else "or"
    val (lhs, explicitLhs) = operandBody(logic.left)
    val (rhs, explicitRhs) = operandBody(logic.right)
    val step = LogicalStep(op, newLogicalOperand(rhs, explicitRhs, op, true, loc(expr)))
    if (!explicitLhs && lhs.size == 1 && lhs[0].kind is Logic && !logicalOperandNeedsParens(lhs[0], op, false)) {
        step.lhsEndRow = bodyEndRow(lhs)
        val (first, steps) = flattenLogical(lhs[0])
        return first to steps + step
    }
    val first = newLogicalOperand(lhs, explicitLhs, op, false, loc(expr))
    step.lhsEndRow = logicalOperandEndRow(first)
    return first to listOf(step)
}

/** The body of an operand, and whether it is a body in braces. */
private fun operandBody(e: Expr): Pair<List<Expr>, Boolean> = (e.kind as? Block)?.let { it.body to true } ?: (listOf(e) to false)

private fun Layout.newLogicalOperand(b: List<Expr>, explicit: Boolean, parentOp: String, rhs: Boolean, node: Loc): LogicalOperand =
    if (explicit || b.size != 1) LogicalOperand(b, true, false, operandBraceLoc(node, b))
    else LogicalOperand(b, false, logicalOperandNeedsParens(b[0], parentOp, rhs), null)

private fun logicalOperandNeedsParens(expr: Expr, parentOp: String, rhs: Boolean): Boolean {
    if (expr.with.isNotEmpty()) return true
    return when (expr.kind) {
        is Logic.Or -> parentOp == "and" || rhs
        is Logic.And -> parentOp == "and" && rhs
        else -> exprRendersBraceLead(expr)
    }
}

private fun Layout.logicalOperandEndRow(o: LogicalOperand): Int {
    if (o.explicit) {
        val row = closingLoc(NO_CHAR, NO_CHAR, '{', '}', o.brace!!).row
        if (row > 0) return row
    }
    return bodyEndRow(o.body)
}

/** The row of the last line of [b]. */
private fun Layout.bodyEndRow(b: List<Expr>): Int {
    if (b.isEmpty()) return 0
    val loc = loc(b.last())
    return loc.row + loc.text.trimEnd(' ', '\t', '\r', '\n').count { it == '\n' }
}

/** The location of the `{` of an explicit operand [b], in the text of the `and` or `or` expression at [node]. */
private fun Layout.operandBraceLoc(node: Loc, b: List<Expr>): Loc {
    if (b.isEmpty()) return node
    var i = minOf(loc(b[0]).offset - node.offset, node.text.length) - 1
    while (i >= 0) {
        if (node.text[i] == '{') {
            return Loc(node.row + node.text.substring(0, i).count { it == '\n' }, node.col, node.offset + i, node.text.substring(i))
        }
        i--
    }
    return node
}

/** True if [expr] is a call of the set union `x | y` (OPA's `isUnionExpr`). */
@Rego4kVolatile fun isUnionExpr(expr: Expr): Boolean {
    val term = (expr.kind as? TermExpr)?.term as? Call ?: return false
    return term.args.size == 2 && term.opName == "or"
}

/** Marks the set union that would come first after the `{` of a rule body, so that it gets parentheses. */
@Rego4kVolatile fun Layout.markUnionLead(expr: Expr) {
    if (isNegated(expr)) return
    if (opaKind(expr) is Logic) {
        val (lhs, _) = flattenLogical(expr)
        if (!lhs.explicit && !lhs.parens) markUnionLead(lhs.body[0])
        return
    }
    if (isUnionExpr(expr)) {
        parenExpr = expr
        return
    }
    val call = (expr.kind as? TermExpr)?.term as? Call ?: return
    val operator = INFIX[call.opName] ?: return
    val lead = when (call.args.size) {
        operator.arity -> call.args[0]
        operator.arity + 1 -> call.args.last()
        else -> null
    }
    if (lead != null && isUnionCall(lead)) parenTerm = lead
}

/** True if [expr] starts with `{` when the formatter writes it. Such an expression needs parentheses as an operand. */
@Rego4kVolatile fun exprRendersBraceLead(expr: Expr): Boolean {
    val term = (expr.kind as? TermExpr)?.term ?: return false
    if (term !is Call) return termRendersBraceLead(term)
    val operator = INFIX[term.opName] ?: return false
    return when (term.args.size) {
        operator.arity -> termRendersBraceLead(term.args[0])
        operator.arity + 1 -> termRendersBraceLead(term.args.last())
        else -> false
    }
}
