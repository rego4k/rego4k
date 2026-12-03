package rego4k.gradle.publishing

import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.w3c.dom.Element
import rego4k.gradle.checks.Check
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Fails if the [pom] of the BOM does not name exactly the [published] modules. The BOM names each module in `packages`.
 * Thus the check fails for a module in `packages` that has no publication, and for a publication outside `packages`.
 */
@CacheableTask
abstract class BomModules : Check() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val pom: RegularFileProperty

    /** The coordinates `group:artifact:version` of each Maven publication of the build, without the BOM. */
    @get:Input
    abstract val published: SetProperty<String>

    init {
        description = "Fails if the BOM does not name exactly the published modules"
    }

    override fun verify() {
        val dependencies = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(pom.get().asFile).getElementsByTagName("dependency")
        val named = (0 until dependencies.length).map { i ->
            val dependency = dependencies.item(i) as Element
            listOf("groupId", "artifactId", "version").joinToString(":") { dependency.getElementsByTagName(it).item(0).textContent }
        }.toSet()
        val errors = (published.get() - named).sorted().map { "The BOM does not name the published module $it." } +
            (named - published.get()).sorted().map { "The BOM names $it, but no module publishes it." }
        if (errors.isNotEmpty()) throw GradleException(errors.joinToString("\n"))
    }
}
