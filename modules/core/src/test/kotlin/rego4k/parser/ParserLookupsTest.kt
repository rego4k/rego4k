package rego4k.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.sources.Comment
import rego4k.ast.sources.Location
import rego4k.parser.annotations.Annotations

/** The tests of the lookups of the parser that a tool can call: [FUTURE_KEYWORDS] and [Annotations.isMetadata]. */
class ParserLookupsTest {
    @Test
    fun `the future keywords are the keywords that an import of future keywords can name`() {
        assertEquals(listOf("and", "contains", "every", "if", "in", "not", "or"), FUTURE_KEYWORDS)
    }

    @Test
    fun `a comment starts a metadata block only in column 1`() {
        val starts = listOf(Comment(Location("p.rego", 1, 1), " METADATA"), Comment(Location("p.rego", 2, 3), " METADATA"), Comment(Location("p.rego", 3, 1), " title: x"))
        assertEquals(listOf(true, false, false), starts.map { with(Annotations) { it.isMetadata } })
    }
}
