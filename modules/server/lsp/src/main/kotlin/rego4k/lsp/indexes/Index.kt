package rego4k.lsp.indexes

import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import rego4k.ast.terms.Var
import rego4k.builtins.Builtins
import rego4k.lsp.resolution.Definition
import rego4k.lsp.resolution.Globals
import rego4k.lsp.resolution.ModuleNames
import rego4k.lsp.resolution.Occurrence
import rego4k.lsp.resolution.Target
import rego4k.lsp.resolution.staticPath
import rego4k.lsp.workspaces.ParsedFile
import rego4k.lsp.workspaces.SourceFile
import rego4k.lsp.workspaces.normalizedUri
import rego4k.optins.Rego4kVolatile

/**
 * The names of all the modules of a workspace: the definitions of the rules and the packages, and each occurrence of a name.
 * A file that does not parse has no names. The functions take a URI in each of its forms (see [normalizedUri]).
 */
class Index(files: List<ParsedFile>, builtins: Builtins) {
    /** The definitions of the rules and the packages, by data path. */
    private val byPath: Map<List<String>, List<Definition>>

    private val occurrences: Map<String, List<Occurrence>>

    /** The definitions of the package and of the rules of each file, by URI, in the order of the source. */
    private val byUri: Map<String, List<Definition>>

    /** The names of each file, by URI. */
    private val namesByUri: Map<String, ModuleNames>

    /** The URIs of the files that do not parse. */
    val unparsed: List<String> = files.filter { it.module == null }.map { it.source.uri }

    init {
        val modules = files.mapNotNull { file -> file.module?.let { file.source to it } }
        val packagePaths = modules.associate { (source, module) -> source.uri to listOf("data") + staticPath(module.pkg)!! }
        // As in OPA, the rules of a package can use the rules of the package in each module by their names.
        val ruleNames = modules.groupBy({ (source, _) -> packagePaths.getValue(source.uri) }) { (_, module) -> module.rules.map { (it.head.ref.head as Var).name } }
            .mapValues { (_, names) -> names.flatten().toSet() }
        val names = modules.map { (source, module) ->
            val packagePath = packagePaths.getValue(source.uri)
            ModuleNames(source, module, Globals(packagePath, ruleNames.getValue(packagePath), module.imports, builtins))
        }
        byPath = names.flatMap { it.definitions }.groupBy { it.path }
        byUri = names.flatMap { it.definitions }.groupBy { it.file.uri }
        occurrences = names.flatMap { it.occurrences }.groupBy { it.uri }
        namesByUri = names.associateBy { it.file.uri }
    }

    /** The source of the file at [uri], or null if the file does not parse. */
    fun source(uri: String): SourceFile? = namesByUri[normalizedUri(uri)]?.file

    /** The globals of the file at [uri], or null if the file does not parse. */
    @Rego4kVolatile fun globals(uri: String): Globals? = namesByUri[normalizedUri(uri)]?.globals

    /**
     * The names of the local vars in the scopes that hold [position] in the file at [uri]. The scope of the args, of the
     * head and of the bodies of a rule is the rule statement. Thus a var of one body is also a var at a position in another body.
     */
    fun localVarsAt(uri: String, position: Position): Set<String> =
        namesByUri[normalizedUri(uri)]?.scopes.orEmpty().filter { it.range.contains(position) }.flatMap { it.localVarNames }.toSet()

    /** The definitions of the package and of the rules of the file at [uri], in the order of the source. */
    fun definitionsIn(uri: String): List<Definition> = byUri[normalizedUri(uri)].orEmpty()

    /** The occurrence of a name at [position] in the file at [uri], or null if no name is there. A position just after a name is on the name. */
    fun at(uri: String, position: Position): Occurrence? =
        occurrences[normalizedUri(uri)].orEmpty().filter { it.range.contains(position) }.minByOrNull { it.range.size() }

    /**
     * The definitions of [target]:
     * - for a local var, its declarations;
     * - for a data path, the rules and the packages with that path. If none has it, the rule whose value holds the path,
     *   for example the rule `data.app.users` for `data.app.users.alice`. If none has it, the rules and the packages below the path.
     * - for a builtin, none.
     */
    fun definitions(target: Target): List<Location> = when (target) {
        is Target.LocalVar -> occurrencesOf(target).filter { it.declaration }.map { Location(it.uri, it.range) }
        is Target.BuiltinFunction -> emptyList()
        is Target.DataPath -> dataDefinitions(target.keys).map { Location(it.file.uri, it.nameRange) }.distinct()
    }

    /** The definitions of the rules and the packages for the data path [keys] (see [definitions]). */
    fun dataDefinitions(keys: List<String>): List<Definition> =
        byPath[keys]
            ?: keys.indices.reversed().firstNotNullOfOrNull { size -> byPath[keys.take(size)]?.filterIsInstance<Definition.Rule>()?.ifEmpty { null } }
            ?: definitionsUnder(keys)

    /** The definitions of the rules and the packages whose data paths start with [keys], also those with the path [keys]. */
    fun definitionsUnder(keys: List<String>): List<Definition> =
        byPath.filterKeys { it.size >= keys.size && it.subList(0, keys.size) == keys }.values.flatten()

    /** Each occurrence of [target] in the workspace. If [includeDeclarations] is false, only the occurrences that do not declare it. */
    fun references(target: Target, includeDeclarations: Boolean): List<Location> =
        occurrencesOf(target).filter { includeDeclarations || !it.declaration }.map { Location(it.uri, it.range) }.distinct()

    /** Each occurrence of [target] in the workspace, with its declarations. */
    fun occurrencesOf(target: Target): List<Occurrence> = occurrences.values.flatten().filter { it.target == target }

    private fun Range.contains(p: Position) = !p.before(start) && !end.before(p)

    private fun Position.before(other: Position) = line < other.line || (line == other.line && character < other.character)

    /** A measure of the size of a range, to find the innermost of two ranges that contain a position. */
    private fun Range.size() = (end.line - start.line) * 100_000L + (end.character - start.character)
}
