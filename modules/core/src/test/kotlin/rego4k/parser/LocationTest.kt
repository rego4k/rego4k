package rego4k.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.Call
import rego4k.errors.RegoException
import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.SomeIn
import org.junit.jupiter.api.assertThrows

/** The locations that the parser gives to the nodes. They are the locations of OPA's parser, as `opa parse --json-include locations` shows them. */
class LocationTest {
    private fun parse(source: String) = Parser().parseModule(source, "p.rego")

    private fun short(l: Location?) = "${l!!.row}:${l.col} ${l.text}"

    @Test
    fun `a column counts the code points of the row, as OPA does`() {
        val rule = parse("package p\n\nq := \"😀\" if { y := 1 }\n").rules.single() as Rule.Defined
        val assign = (rule.body.single().kind as TermExpr).term as Call
        assertEquals("3:15 y", short(assign.args[0].location))
    }

    @Test
    fun `the column of a parse error counts the code points of the row`() {
        val e = assertThrows<RegoException> { parse("package p\n\nq := \"😀\" + ]\n") }
        assertEquals(12, e.errors.first().location!!.col)
    }

    @Test
    fun `the location of a parse error has the text of its token`() {
        val e = assertThrows<RegoException> { parse("package p\n\nq := 1 + ]\n") }
        assertEquals("3:10 ]", short(e.errors.first().location))
    }

    @Test
    fun `the package, an import and its alias have the locations of their keywords and names`() {
        val m = parse("package p\n\nimport data.x as y\n")
        assertEquals("1:1 package", short(m.packageLocation))
        assertEquals("3:1 import", short(m.imports.single().location))
        assertEquals("3:18 y", short(m.imports.single().aliasLocation))
    }

    @Test
    fun `a rule has the text of the whole rule, and its head the text from the name to the value`() {
        val rule = parse("package p\n\ndefault allow := false\n\nf(x) := 1 if { x }\n").rules
        assertEquals(listOf("3:1 default allow := false", "5:1 f(x) := 1 if { x }"), rule.map { short(it.location) })
        assertEquals(listOf("3:9 allow := false", "5:1 f(x) := 1"), rule.map { short(it.head.location) })
    }

    @Test
    fun `an else branch has the text to the end of the rule, and a body without braces has the location of the branch`() {
        val rule = parse("package p\n\nk := 1 if false else := 2 if input.x else if { true }\n").rules.single() as Rule.Defined
        val branch = rule.elseRule!!
        assertEquals("3:17 else := 2 if input.x else if { true }", short(branch.location))
        assertEquals("3:17 else := 2", short(branch.head.location))
        val ref = (branch.body.single().kind as TermExpr).term
        assertEquals(short(branch.location), short(ref.location))
        assertEquals("3:38 else", short(branch.elseRule!!.head.location))
    }

    @Test
    fun `a more body has its location on its head, except on the ref of the head`() {
        val rules = parse("package p\n\nf(x) := 1 if { x } { true }\n").rules
        val head = rules[1].head
        assertEquals(listOf("3:20 { true }", "3:20 { true }", "3:20 { true }"), listOf(head.location, head.args!![0].location, head.value!!.location).map(::short))
        assertEquals("3:1 f", short(head.ref.head.location))
    }

    @Test
    fun `some, every and with have the locations of their keywords and the operator of a call has the location of its token`() {
        val rule = parse("package p\n\nr if {\n\tsome x in [1]\n\tevery y in [1] { y }\n\tx > 0 with input as 1\n}\n").rules.single() as Rule.Defined
        val (some, every, gt) = rule.body
        val s = some.kind as SomeIn
        assertEquals("4:2 some", short(s.location))
        assertEquals("4:7 x in [1]", short(s.membershipLocation))
        assertEquals("4:9 in", short(s.inLocation))
        assertEquals("5:2 every", short((every.kind as Every).location))
        assertEquals("6:4 >", short(((gt.kind as TermExpr).term as Call).op.location))
        assertEquals("6:8 with input as 1", short(gt.with.single().location))
    }

    @Test
    fun `as in OPA, the text of a ref starts at the last token of its head`() {
        val rule = parse("package p\n\nr := [1][0]\n").rules.single()
        assertEquals("3:6 ][0]", short(rule.head.value!!.location))
    }

    @Test
    fun `the location of a comment has the text from the hash to the end of the row`() {
        val m = Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule("package p\n\n#title: t\r\nr := 1 # c\n", "p.rego")
        assertEquals(listOf("3:1 #title: t\r", "4:8 # c"), m.comments.map { short(it.location) })
    }

    /** OPA gave `-` (#9531), `bar(1))` (#7989) and `mask` (#7128). */
    @Test
    fun `the text of a location is the text of the whole node`() {
        fun rule(text: String) = Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule("package p\n$text\n", "p.rego").rules.single()
        assertEquals("-1000", rule("x := -1000").head.value!!.location!!.text.toString())
        val call = ((rule("r if foo(bar(1))") as Rule.Defined).body.single().kind as TermExpr).term as Call
        assertEquals("bar(1)", call.args.single().location!!.text.toString())
        assertEquals("b", rule("a.b if true").head.ref.path.single().location!!.text.toString()) // #6860: no location
        assertEquals("mask contains \"foo\"", rule("mask contains \"foo\"").location!!.text.toString())
    }
}
