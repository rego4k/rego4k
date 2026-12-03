package rego4k.lsp

import org.eclipse.lsp4j.Position
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.api.TestInstance
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.lsp.sessions.LspSession
import rego4k.lsp.sessions.positionAt
import java.io.File
import kotlin.time.Duration

/**
 * The modules of OPA's conformance suite, as real policies. `fetchOpaTests` downloads the suite (see `library.gradle.kts`).
 *
 * For each case, the test opens the modules of the case as a workspace. Each module compiles in OPA, so the server must
 * publish no diagnostics. Then the test sends a definition, a references, a hover, a completion and a prepareRename request
 * at the start of each word of each module, and a rename request if the name can be renamed. It also asks for the outline of
 * each module. No request may fail, and each definition and each edit of a rename must be in the workspace.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpaModulesTest {
    private val session = LspSession(debounce = Duration.ZERO)

    @AfterAll
    fun close() = session.close()

    @TestFactory
    fun `each request succeeds on the modules of each case`(): List<DynamicTest> {
        val root = File(System.getProperty("opa.tests.dir"))
        val files = root.walkTopDown().filter { it.isFile && it.extension == "yaml" }.sorted().toList()
        check(files.size > 100) { "the conformance suite is not in $root" }
        return files.map { file -> DynamicTest.dynamicTest(file.relativeTo(root).path) { examine(file.relativeTo(root).path, file) } }
    }

    @Suppress("UNCHECKED_CAST") // The YAML of a test file is a map with a list of cases. Each case is a map.
    private fun examine(name: String, file: File) {
        val cases = (Load(LoadSettings.builder().build()).loadFromString(file.readText()) as Map<String, Any?>)["cases"] as List<Map<String, Any?>>
        cases.forEachIndexed { i, case ->
            val modules = (case["modules"] as List<String>?).orEmpty().mapIndexed { m, text -> "file:///opa/$name/$i/$m.rego" to text }.toMap()
            if (modules.isEmpty()) return@forEachIndexed
            modules.forEach { (uri, text) -> session.open(uri, text) }
            val diagnostics = session.diagnostics(*modules.keys.toTypedArray())
            assertEquals(modules.keys.associateWith { emptyList<Any>() }, diagnostics.mapValues { (_, list) -> list.map { it.message.left } }, "case $i: ${case["note"]}")
            modules.forEach { (uri, text) ->
                words(text).forEach { position ->
                    session.definitions(uri, position).forEach { assertTrue(it.uri in modules) { "case $i: a definition outside the workspace: $it" } }
                    session.references(uri, position)
                    session.hover(uri, position)
                    session.completion(uri, position)
                    if (session.prepareRename(uri, position) != null) {
                        val edit = session.rename(uri, position, "renamed")
                        assertTrue(edit.changes.keys.all { it in modules }) { "case $i: a rename outside the workspace: ${edit.changes.keys}" }
                    }
                }
                session.outline(uri)
            }
            modules.keys.forEach(session::closeDocument)
        }
        assertEquals(emptyList<String>(), session.logs())
    }

    /** The position of the start of each word of [text]. */
    private fun words(text: String): List<Position> =
        Regex("[A-Za-z_][A-Za-z0-9_]*").findAll(text).map { positionAt(text, it.range.first) }.toList()
}
