package rego4k.signing.encodings

import rego4k.encodings.JsonReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CanonicalJsonTest {
    @Test
    fun `the canonical form has the keys in order, no whitespace, no HTML escapes, and the original text of each number`() {
        val value = JsonReader.parse("""{ "b": 1.0,  "a": [true, null, "<&>"], "c": {"y": 1e3, "x": -0} }""")
        assertEquals("""{"a":[true,null,"<&>"],"b":1.0,"c":{"x":-0,"y":1e3}}""", CanonicalJson.write(value))
    }
}
