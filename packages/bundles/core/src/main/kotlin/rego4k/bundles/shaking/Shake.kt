package rego4k.bundles.shaking

import rego4k.Rego
import rego4k.errors.RegoException
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName

/**
 * A bundle with only the rules and the data that the [entrypoints] can reach. An entrypoint is a path in the data document,
 * in the form that `opa build -e` uses: `authz/allow` is `data.authz.allow`, and `authz` is the whole package.
 *
 * For example, a shared library has many rules, but the `authz/allow` decision uses only some of them:
 * ```rego
 * # lib/roles.rego                                # The shaken bundle keeps this file without `can_audit`:
 * package lib.roles
 *
 * is_admin(user) if user in data.roles.admins     # reachable: authz.allow calls it
 * can_audit(user) if user in data.roles.auditors  # not reachable
 * ```
 * ```
 * val shaken = bundle.shake(rego, "authz/allow")
 * ```
 *
 * The shaken bundle has these files:
 * - Each module that has a reachable rule. It keeps the source text of the reachable rules and their comments,
 *   the `package` declaration, and the imports that the kept rules use. See [shakenSource].
 * - Each data file that has reachable data, with only the reachable data. If the file has only reachable data,
 *   its text does not change. If not, a JSON file keeps the original text of each reachable value (see [shakenJson]),
 *   and a YAML file gets the reachable data again, as YAML.
 * - The `.manifest` and each wasm module, with no change. rego4k cannot shake a wasm module.
 *
 * The shaken bundle does not depend on code or data that the [entrypoints] cannot reach. Thus a change to unreachable code
 * does not change the bytes of the shaken bundle, and its hash shows only changes to the behaviour of the [entrypoints].
 *
 * If an entrypoint has no rules and no data, this function throws a [BundleException].
 * The function compiles the shaken bundle before it returns it. If it does not compile, the function throws a [BundleException].
 *
 * Use the builtins of [rego] for the bundle: the parser needs `yaml.unmarshal` for `# METADATA` blocks,
 * and YAML data files need `yaml.unmarshal` and `yaml.marshal`.
 *
 * If a kept rule calls `rego.metadata.chain()`, the shaken bundle also keeps the package annotations that the chain
 * can include. See [chainPackageDeclarations].
 */
fun Bundle.shake(rego: Rego, vararg entrypoints: String): Bundle {
    val parsed = parse(rego)
    val reachability = Reachability(rego.compileModules(parsed.values.toList()).compiled.root)
    for (entrypoint in entrypoints) {
        val path = entrypoint.split('/').filter { it.isNotEmpty() }
        if (!reachability.hasRules(path) && dataFiles.keys.none { it.dataPath.startsWith(path) || path.startsWith(it.dataPath) }) {
            throw BundleException("the bundle has no rules and no data at the entrypoint $entrypoint")
        }
        reachability.reach(path)
    }

    val kept = reachability.keptSpans()
    val packageDeclarations = chainPackageDeclarations(parsed, kept)
    val shakenModules = parsed.mapNotNull { (name, module) ->
        shakenSource(modules.getValue(name), module, kept[name].orEmpty(), keepPackage = name in packageDeclarations)?.let { name to it }
    }.toMap()
    val shakenDataFiles = dataFiles.mapValues { (name, files) -> files.mapNotNull { shakenDataFile(rego, name, it, reachability.dataPaths) } }.filterValues { it.isNotEmpty() }
    return Bundle(shakenModules, shakenDataFiles, manifest, wasmModules).also { it.check(rego) }
}

/**
 * Compiles the shaken bundle and reads its data, so that a fault in tree shaking stops the build at once,
 * and does not stop the deployment later.
 */
private fun Bundle.check(rego: Rego) {
    try {
        compile(rego)
        data(rego)
    } catch (e: RegoException) {
        throw BundleException("the shaken bundle is not valid. This is a fault in rego4k: ${e.message}", e)
    }
}

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix

/**
 * The data file with only the data at [dataPaths], or null if it has none.
 * A JSON file keeps the original text of the kept values. A YAML file gets the kept data again, as YAML.
 */
private fun shakenDataFile(rego: Rego, name: DataFileName, file: DataFile, dataPaths: Set<List<String>>): DataFile? {
    val dir = name.dataPath
    val relative = dataPaths.mapNotNull { p ->
        when {
            dir.startsWith(p) -> emptyList()
            p.startsWith(dir) -> p.drop(dir.size)
            else -> null
        }
    }
    if (relative.isEmpty()) return null
    if (relative.any { it.isEmpty() }) return file
    val document = file.document(name, rego)
    return if (name.isJson) shakenJson(file.text, relative)?.let { DataFile(it) }
    else shakenData(document, relative)?.let { DataFile.yaml(it, rego) }
}
