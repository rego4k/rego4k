package rego4k.formatter

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.values.RegoText
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** An infix operator of OPA: its text and the number of its operands. */
@Rego4kVolatile class Infix(val text: String, val arity: Int)

/** The builtins that OPA writes as infix operators, by their names. */
@Rego4kVolatile val INFIX = mapOf(
    "eq" to Infix("=", 2), "assign" to Infix(":=", 2),
    "equal" to Infix("==", 2), "neq" to Infix("!=", 2),
    "lt" to Infix("<", 2), "lte" to Infix("<=", 2), "gt" to Infix(">", 2), "gte" to Infix(">=", 2),
    "plus" to Infix("+", 2), "minus" to Infix("-", 2), "mul" to Infix("*", 2), "div" to Infix("/", 2), "rem" to Infix("%", 2),
    "and" to Infix("&", 2), "or" to Infix("|", 2),
    "internal.member_2" to Infix("in", 2), "internal.member_3" to Infix("in", 3),
)

/** The relations and `in`. As an operand of another relation, such a call gets parentheses. */
private val RELATIONS = setOf("==", "!=", "<", ">", "<=", ">=", "in")

/** True if [t] is a call of the set union `|`. */
@Rego4kVolatile fun isUnionCall(t: Term): Boolean = t is Call && t.opName == "or"

/** True if [t] starts with `{` when the formatter writes it. */
@Rego4kVolatile fun termRendersBraceLead(t: Term): Boolean = when (t) {
    is SetTerm -> t.items.isNotEmpty()
    is ObjectTerm, is SetCompr, is ObjectCompr -> true
    is Ref -> termRendersBraceLead(t.head)
    is Call -> INFIX[t.opName]?.takeIf { t.args.size == it.arity }?.let { termRendersBraceLead(t.args[0]) } ?: false
    else -> false
}

/** Writes a call that is an expression of a body: an infix operator, `in`, or a call of a function. */
@Rego4kVolatile fun Layout.writeFunctionCall(call: Call, allComments: Comments): Comments {
    var comments = allComments
    val name = call.opName
    val operator = INFIX[name] ?: return writeFunctionCallPlain(call, comments)
    if (operator.text == "in") return writeInOperator(false, call.args, comments)
    val args = call.args
    when (args.size) {
        operator.arity -> {
            val writeOperand: Layout.(Term, Comments) -> Comments = if (name == "assign") { t, c -> writeTerm(t, c) } else { t, c -> writeRelationOperand(t, c) }
            comments = droppingComments { writeOperand(args[0], comments) }
            write(" ${operator.text} ")
            return if (name == "eq") writeTerm(args[1], comments) else writeOperand(args[1], comments)
        }
        operator.arity + 1 -> {
            comments = droppingComments { writeTerm(args[2], comments) }
            write(" = ")
            comments = droppingComments { writeRelationOperand(args[0], comments) }
            write(" ${operator.text} ")
            return droppingComments { writeRelationOperand(args[1], comments) }
        }
        else -> throw FormatException("$name: arity mismatch")
    }
}

/** Writes a call in the form `f(x, y)`. */
private fun Layout.writeFunctionCallPlain(call: Call, comments: Comments): Comments {
    // As in OPA, the comments that remain after the operator are not kept.
    writeRef(listOf(call.op.head) + call.op.path, comments)
    val loc = operatorLoc(call)
    write("(")
    try {
        return droppingComments { writeIterable(call.args, loc, closingLoc(NO_CHAR, NO_CHAR, '(', ')', loc), comments, listWriter(false)) }
    } finally {
        write(")")
    }
}

/** The location of the operator of [call] in OPA's AST: the text of its ref, for example `data.lib.f`. */
private fun Layout.operatorLoc(call: Call): Loc {
    overrideLoc?.let { return it }
    val head = loc(call.op.head)
    val last = call.op.path.lastOrNull()?.let { loc(it) } ?: head
    if (head.isDefault || last.isDefault) return head
    return source.loc(head.offset, last.offset + last.text.length)
}

/** Writes `x in xs` or `k, x in xs`. */
@Rego4kVolatile fun Layout.writeInOperator(parens: Boolean, operands: List<Term>, allComments: Comments): Comments {
    var comments = allComments
    if (parens) write("(")
    try {
        operands.forEachIndexed { i, operand ->
            when {
                i == operands.lastIndex -> write(" in ")
                i > 0 -> write(", ")
            }
            comments = droppingComments { writeTermParens(true, operand, comments) }
        }
        return comments
    } finally {
        if (parens) write(")")
    }
}

/** Writes an operand of a relation. A relation or `in` as an operand gets parentheses. */
private fun Layout.writeRelationOperand(t: Term, comments: Comments): Comments {
    if (t is Call && INFIX[t.opName]?.text in RELATIONS) return writeTermWithParens(true, t, comments)
    return writeTerm(t, comments)
}

@Rego4kVolatile fun Layout.writeWith(with: With, allComments: Comments, indented: Boolean): Comments {
    var comments = droppingComments { insertComments(allComments, withLoc(with)) }
    if (!indented) write(" ")
    write("with ")
    comments = droppingComments { writeTerm(with.target, comments) }
    write(" as ")
    return ignoringUnexpected { writeTerm(with.value, comments) }
}

/** Writes [term]. [at] replaces the location of the term, as OPA's formatter changes the location of some values. */
@Rego4kVolatile fun Layout.writeTerm(term: Term, comments: Comments, at: Loc? = null): Comments = writeTermWithParens(false, term, comments, at)

/**
 * Writes [term]. If a comment is inside the term at a place where the formatter cannot keep it, writes the source text
 * of the term as it is.
 */
@Rego4kVolatile fun Layout.writeTermWithParens(parens: Boolean, term: Term, comments: Comments, at: Loc? = null): Comments {
    if (comments.isEmpty()) return writeTermParens(parens, term, comments, at)
    val length = length
    val level = level
    try {
        return writeTermParens(parens, term, comments, at)
    } catch (_: UnexpectedComment) {
        truncate(length)
        this.level = level
        val termLoc = at ?: loc(term)
        val pending = beforeEnd
        if (pending != null && termLoc.text.isNotEmpty() && pending.location.row in termLoc.row..termLoc.endRow) beforeEnd = null
        throw UnexpectedComment(writeUnformatted(termLoc, comments))
    }
}

@Rego4kVolatile fun Layout.writeTermParens(parens: Boolean, term: Term, allComments: Comments, at: Loc? = null): Comments {
    var withParens = parens
    if (parenTerm === term) {
        parenTerm = null
        withParens = true
    }
    val termLoc = at ?: loc(term)
    var comments = droppingComments { insertComments(allComments, termLoc) }
    if (!inline) startLine()
    comments = droppingComments {
        when (term) {
            is Ref -> writeRef(listOf(term.head) + term.path, comments)
            is ObjectTerm -> writeObject(term, termLoc, comments)
            is ArrayTerm -> writeArray(term, termLoc, comments)
            is SetTerm -> writeSet(term, termLoc, comments)
            is ArrayCompr -> writeArrayComprehension(term, termLoc, comments)
            is ObjectCompr -> writeObjectComprehension(term, termLoc, comments)
            is SetCompr -> writeSetComprehension(term, termLoc, comments)
            is TemplateString -> writeTemplateString(term, comments)
            is Var -> comments.also { write(formatVar(term)) }
            is Call -> writeCall(withParens, term, comments)
            is Scalar -> comments.also { writeScalar(term, termLoc) }
        }
    }
    if (!inline) startLine()
    return comments
}

/**
 * Writes a scalar. A string keeps its source text from its first quote, so that its escapes do not change. A raw string
 * keeps its source text.
 */
private fun Layout.writeScalar(term: Scalar, loc: Loc) {
    val value = term.value
    if (value !is Str) return write(RegoText.format(value))
    val text = loc.text
    if (text.startsWith("`")) return write(text)
    val quote = text.lastOrNull()?.takeIf { it == '"' || it == '`' }
    val cut = quote?.let { text.indexOf(it) } ?: -1
    if (cut < 0) write(RegoText.quote(value.value)) else write(text.substring(cut))
}

private fun formatVar(v: Var): String = if (v.isWildcard) "_" else v.name

/** Writes a ref. A call at its head that has parentheses in the source keeps them. */
@Rego4kVolatile fun Layout.writeRef(x: List<Term>, allComments: Comments): Comments {
    val head = x[0]
    val parens = head is Call && loc(head).text.startsWith("(")
    var comments = droppingComments { writeTermParens(parens, head, allComments) }
    comments = writeRefPath(x.drop(1), comments)
    return comments
}

/** Writes the keys of a ref: `.name` for a string that can be a var, and brackets for the other keys. */
@Rego4kVolatile fun Layout.writeRefPath(path: List<Term>, allComments: Comments): Comments {
    var comments = allComments
    for (t in path) {
        val value = (t as? Scalar)?.value
        when {
            value is Str -> writeRefStringPath(value.value, t)
            t is Var -> write("[${formatVar(t)}]")
            else -> {
                write("[")
                comments = try {
                    writeTerm(t, comments)
                } catch (e: UnexpectedComment) {
                    write("\n")
                    e.comments
                }
                write("]")
            }
        }
    }
    return comments
}

private fun Layout.writeRefStringPath(s: String, t: Term) {
    if (shouldBracketRefTerm(s, t)) write("[${RegoText.quote(s)}]") else write(".$s")
}

/** True if the string key [s] needs brackets: it is not a var, or it is a keyword in brackets in the source. */
private fun Layout.shouldBracketRefTerm(s: String, t: Term): Boolean {
    if (!VAR_NAME.matches(s)) return true
    return s in options.keywords && loc(t).text.startsWith("\"")
}

private val VAR_NAME = Regex("[a-zA-Z_][a-zA-Z0-9_]*")

/** Writes a call that is a term: an infix operator in parentheses if [parens], `in`, or a call of a function. */
private fun Layout.writeCall(parens: Boolean, call: Call, allComments: Comments): Comments {
    val operator = INFIX[call.opName] ?: return writeFunctionCallPlain(call, allComments)
    if (operator.text == "in") return writeInOperator(parens || operator.arity == 3, call.args, allComments)
    if (call.args.size != operator.arity) throw FormatException("${call.opName}: arity mismatch")
    if (parens) write("(")
    var comments = droppingComments { writeTermParens(true, call.args[0], allComments) }
    write(" ${operator.text} ")
    comments = droppingComments { writeTermParens(true, call.args[1], comments) }
    if (parens) write(")")
    return comments
}

/** Writes a template string: `$"..."`, or `` $`...` `` if it is on more lines. */
private fun Layout.writeTemplateString(ts: TemplateString, allComments: Comments): Comments {
    var comments = allComments
    val multiLine = source.text.startsWith("$`", loc(ts).offset)
    write(if (multiLine) "$`" else "$\"")
    // OPA's parser makes a string part of a placeholder with a scalar, for example `{42}`, and an expression of each
    // other placeholder.
    val parts = ts.parts.map { part ->
        when (part) {
            is Scalar -> (part.value as? Str)?.value ?: RegoText.format(part.value)
            is Term -> Expr(TermExpr(part), location = part.location)
            else -> part
        }
    }
    parts.forEachIndexed { i, part ->
        when (part) {
            is String -> write(if (multiLine) escapeTemplateStringPart(part) else escapeTemplateStringPart(RegoText.quote(part)).let { it.substring(1, it.length - 1) })
            else -> {
                part as Expr
                write("{")
                up()
                val pending = beforeEnd
                if (pending != null) {
                    endLine()
                    startLine()
                } else {
                    val (before, _, _) = partitionComments(comments, loc(part).row)
                    if (before.isNotEmpty()) {
                        write(" ")
                        inline = true
                        writeComments(before)
                        comments = comments.drop(before.size)
                    }
                }
                comments = writeExpr(part, comments)
                (parts.getOrNull(i + 1) as? Expr)?.let { next ->
                    val (before, _, _) = partitionComments(comments, loc(next).row)
                    if (before.isNotEmpty()) {
                        endLine()
                        writeComments(before)
                        comments = comments.drop(before.size)
                        startLine()
                    }
                }
                write("}")
                down()
            }
        }
    }
    write(if (multiLine) "`" else "\"")
    return comments
}

/** Escapes each `{` of a string part of a template string that has no `\` before it (OPA's `EscapeTemplateStringStringPart`). */
private fun escapeTemplateStringPart(s: String): String = buildString {
    s.forEachIndexed { i, c ->
        if (c == '{' && (i == 0 || s[i - 1] != '\\')) append('\\')
        append(c)
    }
}
