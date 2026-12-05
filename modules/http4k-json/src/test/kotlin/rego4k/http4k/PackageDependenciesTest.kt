package rego4k.http4k

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The conversion between http4k `Json` nodes and Values uses only the values, the JSON and the sources of core. It uses
 * `encodings` for two things that Go does: it replaces unpaired surrogates in strings, and it writes an object key that is
 * not a string as JSON text. A JSON tree is a `Source` of a lazy input.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.http4k")

    @Test
    fun `the module uses only the values, the JSON and the sources of core`() {
        classes().that().resideInAPackage("rego4k.http4k..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.http4k..", "rego4k.values..", "rego4k.encodings..", "rego4k.sources")),
            )
            .check(module)
    }
}
