@file:JvmName("BundleShaking")

package rego4k.bundles.shaking

import rego4k.Rego
import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.errors.RegoException
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.bundles.packagePath
import rego4k.bundles.shaking.datafiles.shakenDataFile
import rego4k.bundles.shaking.modules.chainPackageDeclarations
import rego4k.bundles.shaking.modules.shakenSource

/**
 * Makes a bundle with only the rules and the data that the [entrypoints] can reach, and lists the builtins that it needs. An entrypoint is a path in the data document,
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
 * - The `package` declaration of each module whose package is at or below a reachable path. See [reachablePackages].
 * - Each data file that has reachable data, with only the reachable data. If the file has only reachable data,
 *   its text does not change. If not, a JSON file keeps the original text of each reachable value (see [rego4k.bundles.shaking.datafiles.shakenJson]),
 *   and a YAML file gets the reachable data again, as YAML.
 * - The `.manifest`. If the bundle has no wasm modules, the manifest has no change.
 * - If the bundle has wasm modules, the wasm modules and the `wasm` entries of the manifest that [wasm] gives. By default
 *   ([WasmModules.DROP]), the shaken bundle has no wasm modules and no `wasm` entries. See [WasmModules].
 *
 * The shaken bundle does not depend on code or data that the [entrypoints] cannot reach. Thus a change to unreachable code
 * does not change the bytes of the shaken bundle, and its hash shows only changes to the behaviour of the [entrypoints].
 *
 * The result also has the names of the builtins that the shaken bundle needs (see [shakenBuiltins]).
 * Give an engine only these builtins, with `Builtins.only`. See [ShakenBundle].
 *
 * If an entrypoint has no rules and no data, this function throws a [BundleException].
 * If an entrypoint has no rules and the manifest has a `wasm` entry for it, this function also throws a [BundleException].
 * `opa build -t wasm` writes such a bundle: it removes the rules of each entrypoint, because the wasm module holds them.
 * Shake the bundle before `opa build -t wasm`, or shake a bundle that has the Rego and the wasm modules.
 * The function compiles the shaken bundle before it returns it. If it does not compile, the function throws a [BundleException].
 *
 * Use the builtins of [rego] for the bundle: the parser needs `yaml.unmarshal` for `# METADATA` blocks,
 * and YAML data files need `yaml.unmarshal` and `yaml.marshal`.
 *
 * Shake the bundle with the same `MetadataBlocks` option as the engine that uses the shaken bundle. With
 * `MetadataBlocks.COMMENTS`, the rules have no annotations, so tree shaking does not move a block to the rule that it
 * belongs to (see [rego4k.bundles.shaking.modules.MetadataBlocksInBodies]). A block is then a comment like each other comment.
 *
 * If a kept rule calls `rego.metadata.chain()`, the shaken bundle also keeps the package annotations that the chain
 * can include. See [chainPackageDeclarations].
 */
@JvmOverloads
fun Bundle.shake(rego: Rego, vararg entrypoints: String, wasm: WasmModules = WasmModules.DROP): ShakenBundle {
    val parsed = parse(rego)
    val reachability = Reachability(rego.compileModules(parsed.values.toList()).compiled.root)
    for (entrypoint in entrypoints) {
        val path = entrypoint.split('/').filter { it.isNotEmpty() }
        if (!reachability.hasRules(path) && manifest?.wasmEntrypoints.orEmpty().any { it.split('/').filter(String::isNotEmpty) == path }) {
            throw BundleException("the bundle has no Rego for the wasm entrypoint $entrypoint. `opa build -t wasm` removes the rules of each entrypoint. Shake the bundle before `opa build -t wasm`")
        }
        if (!reachability.hasRules(path) && dataFiles.keys.none { it.dataPath.startsWith(path) || path.startsWith(it.dataPath) }) {
            throw BundleException("the bundle has no rules and no data at the entrypoint $entrypoint")
        }
        reachability.reach(path)
    }

    val kept = reachability.keptSpans()
    val packageDeclarations = chainPackageDeclarations(parsed, kept) + reachablePackages(parsed, reachability.dataPaths)
    val shakenModules = parsed.mapNotNull { (name, module) ->
        shakenSource(modules.getValue(name), module, kept[name].orEmpty(), keepPackage = name in packageDeclarations)?.let { name to it }
    }.toMap()
    val shakenDataFiles = dataFiles.mapValues { (name, files) -> files.mapNotNull { shakenDataFile(rego, name, it, reachability.dataPaths) } }.filterValues { it.isNotEmpty() }
    val shaken = Bundle(shakenModules, shakenDataFiles, manifest).also { it.check(rego) }
    val withWasm = if (wasmModules.isEmpty()) shaken else wasm.addTo(shaken.withWasmOf(Bundle()), entrypoints.toList())
    return ShakenBundle(withWasm, shakenBuiltins(rego, reachability.rules, shaken))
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

/**
 * The modules whose package is at or below a path in [dataPaths]. A package with no rules is an empty object in the data
 * document. Thus such a module changes the value of a reachable path, and the shaken bundle must keep its `package` declaration:
 *
 * ```rego
 * package lib.empty      # data.lib is {"empty": {}}
 * ```
 */
private fun reachablePackages(modules: Map<RegoFileName, Module>, dataPaths: Set<List<String>>): Set<RegoFileName> =
    modules.filterValues { module -> dataPaths.any { module.packagePath().startsWith(it) } }.keys

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix

