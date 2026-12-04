package rego4k.site.modules

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File

/**
 * The reader of the build files, on real modules of the repository, and on the lines that it must not read. If a build
 * file of one of these modules changes its dependencies, change this test too.
 */
class ModulesTest {
    private val modules = Modules(File("../..")).byArtifactId

    private fun dependencies(artifactId: String) = modules.getValue(artifactId).dependencies.map {
        when (it) {
            is Dependency.OnModule -> it.artifactId
            is Dependency.OnLibrary -> it.coordinates
        }
    }

    @Test
    fun `core depends only on parser4k`() {
        assertEquals(listOf("dev.forkhandles:parser4k"), dependencies("rego4k-core"))
        assertEquals("modules/core", modules.getValue("rego4k-core").directory)
        assertEquals("dev.rego4k", modules.getValue("rego4k-core").group)
    }

    @Test
    fun `the dependencies of a module are its api and implementation dependencies, in the order of the build file`() {
        assertEquals(
            listOf("rego4k-core", "org.eclipse.lsp4j:org.eclipse.lsp4j", "rego4k-formatter", "rego4k-builtins-stdlib", "rego4k-builtins-re2"),
            dependencies("rego4k-server-lsp"),
        )
        assertEquals(listOf("rego4k-signing-verifier", "rego4k-bundles-core"), dependencies("rego4k-signing-signer"))
        assertEquals("modules/signing/signer", modules.getValue("rego4k-signing-signer").directory)
    }

    @Test
    fun `the BOM is a platform without dependencies`() {
        assertTrue(modules.getValue("rego4k-bom").isPlatform)
        assertEquals(emptyList<String>(), dependencies("rego4k-bom"))
    }

    @Test
    fun `the reader skips comments and the dependencies of the tests`() {
        val buildFile = BuildFile(
            """
            dependencies {
                // implementation(files("old.jar")) was here
                api(project(":core")) // the engine
                implementation(libs.http4k.core)
                testImplementation(files("test.jar"))
                testFixturesApi(project(":server-core"))
            }
            """.trimIndent(),
        )
        assertEquals(listOf(":core", "libs.http4k.core"), buildFile.dependencies)
    }

    @Test
    fun `the reader stops on a dependency in a form that it does not know`() {
        assertThrows<IllegalArgumentException> { BuildFile("dependencies { api(files(\"a.jar\")) }").dependencies }
        assertThrows<IllegalArgumentException> { BuildFile("implementation(\"org.example:library:1.0\")") }
        assertThrows<IllegalArgumentException> { BuildFile("runtimeOnly(libs.http4k.core)") }
        assertThrows<IllegalArgumentException> { BuildFile("listOf(libs.a, libs.b).forEach { implementation(it) }") }
    }

    @Test
    fun `the version catalog gives the coordinates of an accessor, and stops on an unknown accessor`() {
        val catalog = VersionCatalog(File("../../gradle/libs.versions.toml").readText())
        assertEquals("org.http4k:http4k-format-kondor-json", catalog.coordinates("libs.http4k.format.kondor.json"))
        assertThrows<IllegalArgumentException> { catalog.coordinates("libs.no.such.library") }
        assertThrows<IllegalArgumentException> { VersionCatalog("[libraries]\na = { group = \"g\", name = \"a\" }\n") }
    }

    @Test
    fun `the facts replace the marker in the section of a module, and a marker outside a section stops the site`() {
        val facts = ModuleFacts(Modules(File("../..")))
        val page = facts.expand("### `rego4k-signing-verifier`\n\nProse.\n\n${ModuleFacts.MARKER}\n- **Used in**: here")
        assertEquals(
            """
            ### `rego4k-signing-verifier`

            Prose.

            - **Maven**: `dev.rego4k:rego4k-signing-verifier`
            - **Depends on**: [`rego4k-signing-utils`](/docs/modules/#rego4k-signing-utils).
            - **README**: [modules/signing/verifier/README.md](modules/signing/verifier/README.md)
            - **Used in**: here
            """.trimIndent(),
            page,
        )
        assertThrows<IllegalArgumentException> { facts.expand("## Other\n\n${ModuleFacts.MARKER}") }
    }
}
