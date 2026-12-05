package rego4k.formatter

import rego4k.ast.Expr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.traversals.compareTerms
import rego4k.optins.Rego4kVolatile

/** Writes one element of a collection: a term, or a key and a value of an object. */
@Rego4kVolatile typealias ElementWriter = Layout.(Any, Comments) -> Comments

/**
 * The [elements] of a set or an object in the order of their locations. If all the nodes have one location
 * ([Layout.overrideLoc]), they have the order of OPA's AST: the order of the terms of [key].
 */
private fun <T> Layout.inOrder(elements: List<T>, key: (T) -> Term): List<T> =
    if (overrideLoc == null) elements else elements.sortedWith { a, b -> compareTerms(key(a), key(b)) }

@Rego4kVolatile fun Layout.writeObject(obj: ObjectTerm, loc: Loc, comments: Comments): Comments {
    write("{")
    try {
        return writeIterable(inOrder(obj.entries) { it.first }, loc, closingLoc(NO_CHAR, NO_CHAR, '{', '}', loc), comments, objectWriter)
    } finally {
        write("}")
    }
}

@Rego4kVolatile fun Layout.writeArray(arr: ArrayTerm, loc: Loc, comments: Comments): Comments {
    write("[")
    try {
        return droppingComments { writeIterable(arr.items, loc, closingLoc(NO_CHAR, NO_CHAR, '[', ']', loc), comments, listWriter(true)) }
    } finally {
        write("]")
    }
}

/** Writes a set. The empty set is `set()`. As in OPA's AST, the set has each item one time. */
@Rego4kVolatile fun Layout.writeSet(set: SetTerm, loc: Loc, comments: Comments): Comments {
    if (set.items.isEmpty()) {
        write("set()")
        return droppingComments { insertComments(comments, closingLoc(NO_CHAR, NO_CHAR, '(', ')', loc)) }
    }
    write("{")
    try {
        return droppingComments { writeIterable(inOrder(set.items.distinct()) { it }, loc, closingLoc(NO_CHAR, NO_CHAR, '{', '}', loc), comments, listWriter(true)) }
    } finally {
        write("}")
    }
}

@Rego4kVolatile fun Layout.writeArrayComprehension(arr: ArrayCompr, loc: Loc, comments: Comments): Comments {
    write("[")
    try {
        return writeComprehension('[', ']', arr.head, null, arr.body, loc, comments)
    } finally {
        write("]")
    }
}

@Rego4kVolatile fun Layout.writeSetComprehension(set: SetCompr, loc: Loc, comments: Comments): Comments {
    write("{")
    try {
        return writeComprehension('{', '}', set.head, null, set.body, loc, comments)
    } finally {
        write("}")
    }
}

/**
 * Writes an object comprehension. As in OPA, the value gets the row of the comprehension, so that the formatter does not
 * start a new line before it.
 */
@Rego4kVolatile fun Layout.writeObjectComprehension(obj: ObjectCompr, loc: Loc, allComments: Comments): Comments {
    write("{")
    try {
        val valueLoc = loc(obj.value).let { Loc(loc.row, it.col, it.offset, it.text, it.isDefault) }
        val paren = isUnionCall(obj.key)
        if (paren) write("(")
        val comments = droppingComments { writeTerm(obj.key, allComments) }
        if (paren) write(")")
        write(": ")
        return writeComprehension('{', '}', obj.value, valueLoc, obj.body, loc, comments)
    } finally {
        write("}")
    }
}

private fun Layout.writeComprehension(openChar: Char, closeChar: Char, term: Term, termAt: Loc?, body: List<Expr>, loc: Loc, allComments: Comments): Comments {
    val termLoc = termAt ?: loc(term)
    if (termLoc.row - loc.row >= 1) {
        endLine()
        startLine()
    }
    val parens = term is Call && (isUnionCall(term) || termLoc.text.startsWith("("))
    val comments = droppingComments { writeTermParens(parens, term, allComments, termAt) }
    write(" |")
    return writeComprehensionBody(openChar, closeChar, body, termLoc, loc, comments)
}

/**
 * Writes the body of a comprehension, of `every` or of `not { ... }`: on its own lines if the source has it on more lines
 * than the term before it, else on one line with `;` between the expressions.
 */
@Rego4kVolatile fun Layout.writeComprehensionBody(openChar: Char, closeChar: Char, body: List<Expr>, term: Loc, compr: Loc, allComments: Comments): Comments {
    var comments = allComments
    val lines = groupIterable(body, term)
    if (loc(body[0]).row - term.row > 0 || lines.size > 1) {
        endLine()
        up()
        try {
            comments = writeBody(body, comments)
            return droppingComments { insertComments(comments, closingLoc(NO_CHAR, NO_CHAR, openChar, closeChar, compr)) }
        } finally {
            down()
            startLine()
        }
    } else {
        write(" ")
        body.forEachIndexed { i, expr ->
            comments = writeExpr(expr, comments)
            if (i < body.lastIndex) write("; ")
        }
    }
    return droppingComments { insertComments(comments, closingLoc(NO_CHAR, NO_CHAR, openChar, closeChar, compr)) }
}

/**
 * Writes the elements of a collection, of the args of a call or of a function head. The elements on one row of the
 * source stay on one line. If the elements are on more rows, each row becomes a line with a `,` at its end.
 */
@Rego4kVolatile fun Layout.writeIterable(elements: List<Any>, last: Loc, close: Loc, allComments: Comments, fn: ElementWriter): Comments {
    var comments = allComments
    val lines = groupIterable(elements, last)
    var newlinePrecedesItem = false
    if (lines.size == 1) {
        if (comments.any { it.location.row > last.row && it.location.row < close.row }) throw UnexpectedComment(comments)
        if (elements.isNotEmpty()) {
            val cut = last.text.indexOf(elementLoc(elements[0]).text)
            if (cut > 0) newlinePrecedesItem = last.text.substring(0, cut).indexOf('\n') > 0
        }
    }
    val isMultiline = lines.size > 1 || newlinePrecedesItem
    if (isMultiline) {
        delayBeforeEnd()
        startMultilineSeq()
    }
    lines.forEachIndexed { i, line ->
        comments = droppingComments { writeIterableLine(line, comments, fn) }
        if (i < lines.lastIndex) {
            write(",")
            endLine()
            startLine()
        }
    }
    if (isMultiline) {
        write(",")
        endLine()
        comments = droppingComments { insertComments(comments, close) }
        down()
        startLine()
    }
    return comments
}

private fun Layout.writeIterableLine(elements: List<Any>, allComments: Comments, fn: ElementWriter): Comments {
    var comments = allComments
    elements.forEachIndexed { i, e ->
        comments = if (i < elements.lastIndex) droppingComments { fn(e, comments) } else fn(e, comments)
        if (i < elements.lastIndex) write(", ")
    }
    return comments
}

/** The location of an element: a term, the key of an object entry, or an expression. */
private fun Layout.elementLoc(e: Any): Loc = when (e) {
    is Term -> loc(e)
    is Pair<*, *> -> loc(e.first as Term)
    else -> loc(e as Expr)
}

/**
 * The elements in the order of the source, in lines: the elements on one row of the source are on one line. As in OPA,
 * if an element has a term that the parser made without a location, or a var that the compiler generated, the elements
 * stay in their order on one line.
 */
private fun Layout.groupIterable(elements: List<Any>, start: Loc): List<List<Any>> {
    if (elements.any(::hasUnknownLocation)) return listOf(elements)
    val sorted = elements.sortedWith(compareBy({ elementLoc(it).row }, { elementLoc(it).col }))
    val lines = mutableListOf<MutableList<Any>>(mutableListOf())
    var last = start
    sorted.forEachIndexed { i, e ->
        val loc = elementLoc(e)
        if (loc.row - last.row > 0 && i > 0) lines += mutableListOf<Any>()
        last = loc
        lines.last() += e
    }
    return lines
}

/** Writes an object entry. A set union as a key or as a value gets parentheses. */
private val objectWriter: ElementWriter = { x, allComments ->
    val (key, value) = x as Pair<*, *>
    key as Term
    value as Term
    val paren = isUnionCall(key)
    if (paren) write("(")
    val comments = droppingComments { writeTerm(key, allComments) }
    if (paren) write(")")
    write(": ")
    val union = isUnionCall(value)
    if (union) write("(")
    try {
        writeTerm(value, comments)
    } finally {
        if (union) write(")")
    }
}

/** Writes an item of a list. A set union gets parentheses if [parenUnionCalls] is true, or if it has them in the source. */
@Rego4kVolatile fun listWriter(parenUnionCalls: Boolean): ElementWriter = { x, comments ->
    val t = x as Term
    val parens = isUnionCall(t) && (parenUnionCalls || loc(t).text.startsWith("("))
    if (parens) write("(")
    try {
        writeTerm(t, comments)
    } finally {
        if (parens) write(")")
    }
}

/**
 * True if [element] has a term without a location, for example the `0` of `-x`, or a var that the compiler generated.
 * A ref and the operator of a call can have no location in rego4k's AST, but OPA's parser gives them one.
 */
private fun hasUnknownLocation(element: Any?): Boolean = when (element) {
    is Pair<*, *> -> false // OPA does not walk the terms of an object entry here.
    is Expr -> when (val k = element.kind) {
        is TermExpr -> hasUnknownLocation(k.term)
        is SomeDecl -> k.vars.any(::hasUnknownLocation)
        is SomeIn -> listOfNotNull(k.key, k.value, k.collection).any(::hasUnknownLocation)
        is Every -> listOfNotNull(k.key, k.value, k.domain).any(::hasUnknownLocation) || k.body.any(::hasUnknownLocation)
        is Block -> k.body.any(::hasUnknownLocation)
        is Not -> hasUnknownLocation(k.expr)
        is Logic -> hasUnknownLocation(k.left) || hasUnknownLocation(k.right)
    } || element.with.any { hasUnknownLocation(it.target) || hasUnknownLocation(it.value) }
    is Call -> element.args.any(::hasUnknownLocation)
    is Ref -> (listOf(element.head) + element.path).any(::hasUnknownLocation)
    is Term -> element.location == null || element is Var && element.name.startsWith("__local") || when (element) {
        is ArrayTerm -> element.items.any(::hasUnknownLocation)
        is SetTerm -> element.items.any(::hasUnknownLocation)
        is ObjectTerm -> element.entries.any(::hasUnknownLocation)
        is ArrayCompr -> hasUnknownLocation(element.head) || element.body.any(::hasUnknownLocation)
        is SetCompr -> hasUnknownLocation(element.head) || element.body.any(::hasUnknownLocation)
        is ObjectCompr -> hasUnknownLocation(element.key) || hasUnknownLocation(element.value) || element.body.any(::hasUnknownLocation)
        is TemplateString -> element.parts.any { it !is String && hasUnknownLocation(it) }
        else -> false
    }
    else -> false
}
