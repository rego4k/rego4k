package rego4k.bundles.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DataFileNameTest {
    /** The expected paths come from `opa eval -b` of OPA 1.23.0. */
    @Test
    fun `the data path is the cleaned directory, as in OPA`() {
        for ((name, path) in listOf(
            "data.json" to emptyList(),
            "roles/admin/data.json" to listOf("roles", "admin"),
            ".hidden/data.json" to listOf("hidden"),
            "/./a/data.json" to listOf("a"),
            "a/./b/data.json" to listOf("a", "b"),
            "a//b/data.json" to listOf("a", "b"),
            "a/../b/data.json" to listOf("b"),
            "../x/data.yaml" to listOf("x"),
        )) assertEquals(path, DataFileName(name).dataPath, name)
    }
}
