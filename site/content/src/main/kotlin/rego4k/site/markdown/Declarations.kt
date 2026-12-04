package rego4k.site.markdown

import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.renderer.html.AttributeProvider
import rego4k.site.examples.Example
import java.io.File

/**
 * The top-level declarations (classes, interfaces and objects) of the library code below `modules` of the
 * [repository]. A page links a declaration by its name, with a link to `decl:<name>`, for example
 * `[declaration](decl:RegoCache)`. If two packages declare the name, the link gives the package too, for example
 * `decl:rego4k.Rego`. The site shows the line of the declaration on GitHub. The path and the line come from the source
 * when the site is written, so a link stays right when the code moves. A name that no file declares stops the site.
 */
class Declarations(private val repository: File) : AttributeProvider {
    /** A declaration: its package, the path of its file from the root of the repository, and its line. */
    class Declaration(val packageName: String, val path: String, val line: Int)

    /** The URL of the declaration with the [name] (`Name` or `package.Name`) on GitHub, at its line. */
    fun url(name: String): String {
        val simpleName = name.substringAfterLast('.')
        val packageName = name.substringBeforeLast('.', "")
        val found = byName[simpleName].orEmpty().filter { packageName.isEmpty() || it.packageName == packageName }
        val declaration = requireNotNull(found.singleOrNull()) {
            "The link decl:$name needs one declaration below modules/, and there are ${found.size}: ${found.map { it.path }}. Give the package."
        }
        return "${Example.GITHUB_FILES}${declaration.path}#L${declaration.line}"
    }

    override fun setAttributes(node: Node, tagName: String, attributes: MutableMap<String, String>) {
        if (node is Link && node.destination.startsWith(SCHEME)) attributes["href"] = url(node.destination.removePrefix(SCHEME))
    }

    /** Each declaration of the library code, by its simple name. */
    private val byName: Map<String, List<Declaration>> by lazy {
        repository.resolve("modules").walkTopDown()
            .onEnter { it.name !in setOf("build", "test", "testFixtures") }
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                val path = file.relativeTo(repository).invariantSeparatorsPath
                val lines = file.readLines()
                val packageName = lines.firstOrNull { it.startsWith("package ") }?.removePrefix("package ")?.trim().orEmpty()
                lines.asSequence().withIndex().mapNotNull { (i, line) ->
                    declaration.find(line)?.let { it.groupValues[1] to Declaration(packageName, path, i + 1) }
                }
            }
            .groupBy({ it.first }, { it.second })
    }

    private companion object {
        const val SCHEME = "decl:"

        /** A top-level class, interface or object, after its annotations and modifiers. */
        val declaration = Regex("""^(?:@\w+(?:\([^)]*\))?\s+)*(?:(?:public|data|sealed|abstract|open|fun|enum|value|annotation|inline)\s+)*(?:interface|class|object)\s+(\w+)""")
    }
}
