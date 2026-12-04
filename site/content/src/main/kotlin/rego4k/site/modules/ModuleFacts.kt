package rego4k.site.modules

import rego4k.site.pages.Contents

/**
 * The facts of each module that the build files give, as Markdown for the page of the modules: its Maven coordinates,
 * its dependencies and its README. The page holds the prose of a module in its section, under the heading
 * ``### `rego4k-core` ``. The line [MARKER] in the section shows where the facts go. Another heading ends the section.
 * The generator reads the facts from the build files each time that it writes the site. Thus the facts cannot get out
 * of date, and the prose stays in the Markdown.
 */
class ModuleFacts(private val modules: Modules) {
    /** The Markdown [source] with the facts of its module in place of each [MARKER]. */
    fun expand(source: String): String {
        var module: Module? = null
        return source.lines().flatMap { line ->
            if (line.startsWith("#")) module = heading.matchEntire(line)?.let { modules.byArtifactId[it.groupValues[1]] }
            if (line != MARKER) listOf(line)
            else facts(requireNotNull(module) { "The line $MARKER is not in the section of a module." })
        }.joinToString("\n")
    }

    /** The facts of the [module], as the items of a Markdown list. */
    fun facts(module: Module): List<String> = listOf(
        "- **Maven**: `${module.group}:${module.artifactId}`",
        "- **Depends on**: " + dependsOn(module),
        "- **README**: [${module.directory}/README.md](${module.directory}/README.md)",
    )

    private fun dependsOn(module: Module): String = when {
        module.isPlatform -> "no module. It is a platform that names the version of each other module."
        module.dependencies.isEmpty() -> "no other module or library."
        else -> module.dependencies.joinToString(", ", postfix = ".") { dependency ->
            when (dependency) {
                is Dependency.OnModule -> "[`${dependency.artifactId}`](${Contents.module(dependency.artifactId)})"
                is Dependency.OnLibrary -> "`${dependency.coordinates}`"
            }
        }
    }

    companion object {
        /** The line in the section of a module that the facts replace. */
        const val MARKER = "<!-- module facts -->"

        /** The heading of the section of a module, for example ``### `rego4k-core` ``. */
        private val heading = Regex("""### `(rego4k-[\w-]+)`""")
    }
}
