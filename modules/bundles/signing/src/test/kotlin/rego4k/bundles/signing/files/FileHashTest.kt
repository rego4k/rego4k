package rego4k.bundles.signing.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import rego4k.optins.Rego4kVolatile

/** The tests of [isStructuredFile]. */
@OptIn(Rego4kVolatile::class)
class FileHashTest {
    @ParameterizedTest
    @CsvSource(
        "data.json, true", "a/b/data.yml, true", ".manifest, true", "a/data.yaml, true",
        "policy.rego, false", "a/other.json, false", "a/data.json.bak, false",
    )
    fun `OPA hashes the data files and the manifest in their canonical form`(path: String, structured: Boolean) {
        assertEquals(structured, isStructuredFile(path))
    }
}
