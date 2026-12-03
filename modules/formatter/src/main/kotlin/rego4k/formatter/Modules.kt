package rego4k.formatter

import rego4k.ast.Expr
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Comment
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.values.Bool
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** An import as OPA's formatter writes it. An import that the formatter [added] has a location that it computed. */
@Rego4kVolatile class ModuleImport(val path: Ref, val alias: String?, val loc: Loc, val added: Boolean)

/**
 * A rule in the form of OPA's AST. OPA's parser gives these locations:
 * - [loc]: the rule from its first token to the end of its `else` branches. A rule of a more body starts at its `{`,
 *   and an `else` branch starts at its `else`.
 * - [headLoc]: the head from its name to its last token. All the nodes of the head of a rule of a more body have the
 *   location of the body. The head of an `else` branch starts at `else`.
 * - [bodyAtRuleLoc]: true for an `else` branch with a body without braces. Each node of that body has the location of the branch.
 */
@Rego4kVolatile class RuleView(
    val rule: Rule,
    val loc: Loc,
    val headLoc: Loc,
    val isElse: Boolean,
    val chained: Boolean,
    val bodyAtRuleLoc: Boolean,
    val elseView: RuleView?,
) {
    val isDefault get() = rule is Rule.Default
    val body: List<Expr> get() = (rule as? Rule.Defined)?.body.orEmpty()

    /**
     * True if the body is `true` and the rule has no `else` (OPA's `isExpandedConst`). OPA's parser gives this body to a
     * rule without a body, for example `p := 1`, so the formatter writes such a rule without a body.
     */
    val isExpandedConst: Boolean get() =
        elseView == null && (body.isEmpty() || body.size == 1 && body[0].with.isEmpty() && ((body[0].kind as? TermExpr)?.term).isTrue)

    /** The head ref as OPA's list of terms: the name and the keys. */
    val ref: List<Term> get() = listOf(rule.head.ref.head) + rule.head.ref.path

    /**
     * The key of the head in OPA's AST. A `contains` rule has its key. As in OPA's parser, a rule `p[x] if ...` with a
     * key that is not ground or is a ref also has the key `x`.
     */
    val key: Term? get() {
        val head = rule.head
        if (head.key != null) return head.key
        val second = head.ref.path.singleOrNull() ?: return null
        val hasIf = rule is Rule.Defined && !isElse && rule.body.isNotEmpty()
        return second.takeIf { hasIf && head.args == null && (!second.isGround || second is Ref) }
    }

    /** The value of the head, or null for a `contains` rule. A rule without a value has the value `true`. */
    val value: Term? get() = if (rule.head.key != null) null else rule.head.value ?: Scalar(Bool.TRUE)

    /**
     * True if the value is the `true` that OPA's parser gives to a rule `p.q if ...`, `p[x] if ...` or `f(x)` with the
     * location of the head. The formatter does not write such a value.
     */
    val valueAtHead: Boolean get() {
        val head = rule.head
        if (isElse || head.value != null || head.key != null || rule !is Rule.Defined) return false
        return if (head.args == null) head.ref.path.size == 1 && rule.body.isNotEmpty() else rule.body.isEmpty()
    }
}

/** True if this term is the literal `true`. */
@Rego4kVolatile val Term?.isTrue: Boolean get() = this is Scalar && value == Bool.TRUE

/** True if the term has no var (OPA's `IsGround`). */
@Rego4kVolatile val Term.isGround: Boolean get() = when (this) {
    is Var -> false
    is Scalar -> true
    is Ref -> head.isGround && path.all { it.isGround }
    is rego4k.ast.terms.ArrayTerm -> items.all { it.isGround }
    is rego4k.ast.terms.SetTerm -> items.all { it.isGround }
    is rego4k.ast.terms.ObjectTerm -> entries.all { (k, v) -> k.isGround && v.isGround }
    else -> false
}

/** Writes the module (OPA's `writeModule`). */
@Rego4kVolatile fun Layout.writeModule(module: Module, imports: List<ModuleImport>, rules: List<RuleView>, allComments: Comments) {
    var comments = allComments.sortedWith(compareBy({ it.location.row }, { it.location.col }))
    var others: List<Any> = (imports + rules).sortedWith(compareBy({ locOf(it).row }, { locOf(it).col }))
    var added = emptyList<ModuleImport>()
    if (addedImportFollowsRule(others)) {
        added = others.filter { it is ModuleImport && it.added }.map { it as ModuleImport }
        others = others - added.toSet()
    }
    comments = writePackage(module, comments)
    comments = writeImports(added, comments)
    while (others.isNotEmpty()) {
        val importsGroup = others.takeWhile { it is ModuleImport }.map { it as ModuleImport }
        others = others.drop(importsGroup.size)
        comments = writeImports(importsGroup, comments)
        val rulesGroup = others.takeWhile { it is RuleView }.map { it as RuleView }
        others = others.drop(rulesGroup.size)
        comments = writeRules(rulesGroup, comments)
    }
    comments.forEachIndexed { i, c ->
        writeLine(c.string)
        if (i == comments.lastIndex) write("\n")
    }
}

private fun locOf(x: Any): Loc = when (x) {
    is ModuleImport -> x.loc
    else -> (x as RuleView).loc
}

/** True if an import that the formatter added would come at or after the first rule. */
private fun addedImportFollowsRule(others: List<Any>): Boolean {
    val firstRule = others.filterIsInstance<RuleView>().minOfOrNull { it.loc.row } ?: return false
    return others.any { it is ModuleImport && it.added && it.loc.row >= firstRule }
}

/** Writes the package declaration. OPA writes the first name of the path as a var, and the other keys as a ref. */
private fun Layout.writePackage(module: Module, comments: Comments): Comments {
    val start = module.packageSpan!!.start
    val result = insertComments(comments, source.loc(start, start))
    startLine()
    write("package ")
    val first = (module.pkg.head as? Var)?.name ?: ((module.pkg.head as Scalar).value as Str).value
    write(first)
    writeRefPath(module.pkg.path, emptyList())
    blankLine()
    return result
}

/** Writes the groups of imports. Each group is sorted. A comment on the row of an import comes after the import. */
@Rego4kVolatile fun Layout.writeImports(imports: List<ModuleImport>, allComments: Comments): Comments {
    val onRow = HashMap<ModuleImport, Comment>()
    var comments = allComments.filter { c ->
        val i = imports.firstOrNull { it.loc.row == c.location.row } ?: return@filter true
        onRow[i] = c
        false
    }
    for (group in groupImports(imports)) {
        comments = insertComments(comments, group[0].loc)
        for (i in group.sortedWith(::compareImports)) {
            startLine()
            writeImport(i)
            onRow[i]?.let { write(" " + it.string) }
            endLine()
        }
        blankLine()
    }
    return comments
}

/** The imports in groups: a blank line between two imports starts a new group. */
private fun groupImports(imports: List<ModuleImport>): List<List<ModuleImport>> {
    if (imports.isEmpty()) return emptyList()
    val groups = mutableListOf(mutableListOf(imports[0]))
    for (i in imports.drop(1)) {
        if (i.loc.row - groups.last().last().loc.row > 1) groups += mutableListOf<ModuleImport>()
        groups.last() += i
    }
    return groups
}

private fun Layout.writeImport(imp: ModuleImport) {
    write("import ")
    writeRef(listOf(imp.path.head) + imp.path.path, emptyList())
    imp.alias?.let { write(" as $it") }
}

/** Writes the rules. A blank line separates two rules, except two one-line rules on adjacent rows. */
private fun Layout.writeRules(rules: List<RuleView>, allComments: Comments): Comments {
    var comments = allComments
    rules.forEachIndexed { i, rule ->
        comments = ignoringUnexpected { insertComments(comments, rule.loc) }
        comments = ignoringUnexpected { writeRule(rule, false, comments) }
        if (i < rules.lastIndex && groupableOneLiner(rule)) {
            val next = rules[i + 1]
            if (groupableOneLiner(next) && next.loc.row == rule.loc.row + 1) return@forEachIndexed
        }
        blankLine()
    }
    return comments
}

/** True if the rule is on one line, so that it can come in a group with the rules next to it. */
private fun groupableOneLiner(rule: RuleView): Boolean {
    if (rule.isDefault || rule.elseView != null || rule.body.size > 1) return false
    return !(rule.body.size == 1 && isSetTerm(rule.body[0]))
}

/** Writes a rule, or an `else` branch if [isElse] is true. */
@Rego4kVolatile fun Layout.writeRule(rule: RuleView, isElse: Boolean, allComments: Comments): Comments {
    if (!isElse) startLine()
    if (rule.isDefault) write("default ")
    val isExpandedConst = rule.isExpandedConst
    writeCommentOnFinalLine = isExpandedConst
    var unexpectedComment = false
    var comments = try {
        writeHead(rule, isExpandedConst, allComments)
    } catch (e: UnexpectedComment) {
        unexpectedComment = true
        e.comments
    }
    if (rule.body.isEmpty() || isExpandedConst) {
        endLine()
        return comments
    }
    writeCommentOnFinalLine = true
    val body = rule.body
    val saved = overrideLoc
    if (rule.bodyAtRuleLoc) overrideLoc = rule.loc
    try {
        write(" if")
        if (body.size == 1 && loc(body[0]).row == rule.headLoc.endRow && !isSetTerm(body[0])) {
            write(" ")
            comments = ignoringUnexpected { writeExpr(body[0], comments) }
            endLine()
            overrideLoc = saved
            if (rule.elseView != null) comments = writeElse(rule, comments)
            return comments
        }
        if (unexpectedComment && comments.isNotEmpty()) {
            write(" { ")
        } else {
            write(" {")
            endLine()
        }
        if (!isElse) markUnionLead(body[0])
        up()
        comments = ignoringUnexpected { writeBody(body, comments) }
    } finally {
        overrideLoc = saved
    }
    val closeLoc = when {
        !rule.isElse && rule.rule.head.args != null -> closingLoc('(', ')', '{', '}', rule.loc)
        rule.rule.head.key != null -> closingLoc('[', ']', '{', '}', rule.loc)
        else -> closingLoc(NO_CHAR, NO_CHAR, '{', '}', rule.loc)
    }
    comments = insertComments(comments, closeLoc)
    down()
    startLine()
    write("}")
    if (rule.elseView != null) comments = writeElse(rule, comments)
    return comments
}

/** Writes the `else` branch of [rule], on the line of the closing brace if the source has it there. */
private fun Layout.writeElse(rule: RuleView, comments: Comments): Comments {
    val elseView = rule.elseView!!
    val ruleLines = rule.loc.text.split("\n")
    val relativeElseRow = elseView.loc.row - rule.loc.row
    val wasInline = relativeElseRow > 0 && relativeElseRow < ruleLines.size && !ruleLines[relativeElseRow].trim().startsWith("else")
    val hasCommentAbove = comments.isNotEmpty() && comments[0].location.row - elseView.headLoc.row < 0 || beforeEnd != null
    if (!hasCommentAbove && wasInline) {
        write(" ")
    } else {
        blankLine()
        startLine()
    }
    val result = insertComments(comments, elseView.headLoc)
    if (hasCommentAbove && !wasInline) startLine()
    return writeRule(elseView, true, result)
}

/** Writes the head of a rule: its ref, its args, its key and its value. */
private fun Layout.writeHead(rule: RuleView, isExpandedConst: Boolean, allComments: Comments): Comments {
    val saved = overrideLoc
    if (rule.chained) overrideLoc = rule.loc
    try {
        return writeHeadParts(rule, isExpandedConst, allComments)
    } finally {
        overrideLoc = saved
    }
}

private fun Layout.writeHeadParts(rule: RuleView, isExpandedConst: Boolean, allComments: Comments): Comments {
    var comments = allComments
    val head = rule.rule.head
    val ref = rule.ref
    val key = rule.key
    val value = rule.value
    if (rule.isElse) {
        comments = writeTerm(Var("else"), comments, rule.headLoc)
    } else if (options.refHeads || ref.size == 1) {
        comments = writeRef(ref, comments)
    } else {
        if (comments.isNotEmpty() && loc(ref[1]).row == comments[0].location.row) return writeUnformatted(rule.headLoc, comments)
        write(ref[0].text())
        write("[")
        write(ref[1].text())
        write("]")
    }
    val args = if (rule.isElse) null else head.args
    if (!args.isNullOrEmpty()) {
        write("(")
        try {
            comments = writeIterable(args, rule.headLoc, closingLoc(NO_CHAR, NO_CHAR, '(', ')', rule.headLoc), comments, listWriter(false))
        } finally {
            write(")")
        }
    }
    if (key != null && value == null) {
        write(" contains ")
        comments = writeTerm(key, comments)
    }
    if (value != null && (key != null || !value.isTrue || isExpandedConst || rule.isDefault)) {
        val isRegoV1RefConst = isExpandedConst && key == null && args.isNullOrEmpty()
        if (rule.valueAtHead && value.isTrue && !isRegoV1RefConst) return comments
        write(" := ")
        comments = writeTerm(value, comments, rule.headLoc.takeIf { rule.isElse || rule.valueAtHead })
    }
    return comments
}

/** Writes the source text at [location], and gives the comments after it (OPA's `writeUnformatted`). */
@Rego4kVolatile fun Layout.writeUnformatted(location: Loc, current: Comments): Comments {
    if (location.text.isEmpty()) throw FormatException("original unformatted text is empty")
    val rowNum = location.text.count { it == '\n' } + 1
    write(location.text)
    val result = mutableListOf<Comment>()
    for (c in current) {
        if (writeCommentOnFinalLine && c.location.row == location.row + rowNum - 1) {
            write(" ")
            write(c.location.text.toString())
            continue
        }
        if (c.location.row < location.row + rowNum - 1) continue
        result += c
    }
    return result
}

/** Runs [write]. If it finds an unexpected comment, gives the comments that remain after it, and continues. */
@Rego4kVolatile inline fun ignoringUnexpected(write: () -> Comments): Comments =
    try {
        write()
    } catch (e: UnexpectedComment) {
        e.comments
    }

/** Runs [write]. If it finds an unexpected comment, the comments that remain are lost, as OPA's `return nil, err` does. */
@Rego4kVolatile inline fun droppingComments(write: () -> Comments): Comments =
    try {
        write()
    } catch (_: UnexpectedComment) {
        throw UnexpectedComment(emptyList())
    }

/** Compares two imports as OPA's `Import.Compare`: by their paths, then by their aliases. */
private fun compareImports(a: ModuleImport, b: ModuleImport): Int {
    val pa = listOf(a.path.head) + a.path.path
    val pb = listOf(b.path.head) + b.path.path
    for (i in 0 until minOf(pa.size, pb.size)) {
        val c = compareKeys(pa[i], pb[i])
        if (c != 0) return c
    }
    if (pa.size != pb.size) return pa.size.compareTo(pb.size)
    return (a.alias ?: "").compareTo(b.alias ?: "")
}

/** Compares two keys of an import path: a string comes before a var, as in OPA's order of the types. */
private fun compareKeys(a: Term, b: Term): Int {
    fun rank(t: Term) = if (t is Var) 1 else 0
    fun name(t: Term) = (t as? Var)?.name ?: (((t as? Scalar)?.value as? Str)?.value ?: t.text())
    return if (rank(a) != rank(b)) rank(a).compareTo(rank(b)) else name(a).compareTo(name(b))
}
