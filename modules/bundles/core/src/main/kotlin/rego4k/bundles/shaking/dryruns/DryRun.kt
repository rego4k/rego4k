package rego4k.bundles.shaking.dryruns

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.shake

/**
 * What [shake] does to each file of a bundle, without a change to the bundle: for each module and each data file, the
 * lines that the shaken bundle keeps, deletes and adds (see [DryRunFile]), and the [builtins] that the shaken bundle
 * needs (see `ShakenBundle.builtins`). A tool can show it before a user deploys the shaken bundle.
 *
 * ```
 * val dryRun = bundle.shakeDryRun(rego, "authz/allow")
 * dryRun.removedFiles   // 1: lib/time.rego has no rule that authz/allow can reach
 * ```
 */
data class DryRun(
    /** The modules, then the data files, in the order of the bundle. */
    val files: List<DryRunFile>,
    /** The names of the builtins that the shaken bundle needs, in alphabetical order. */
    val builtins: Set<String>,
) {
    val keptLines: Int get() = files.sumOf { it.keptLines }
    val deletedLines: Int get() = files.sumOf { it.deletedLines }
    val addedLines: Int get() = files.sumOf { it.addedLines }

    /** The number of files that the shaken bundle has. */
    val keptFiles: Int get() = files.count { !it.removed }

    /** The number of files that the shaken bundle does not have. */
    val removedFiles: Int get() = files.count { it.removed }
}

/**
 * The dry run of `shake(rego, *entrypoints)` on this bundle. It compares the text of each module and each data file with
 * its text in the shaken bundle. The shaken bundle has no example inputs, and with the default `WasmModules.DROP`, no
 * wasm modules. The dry run does not show them, and it does not show the `.manifest`, which changes only for wasm modules.
 *
 * A tar archive can have two data files at one path. Then the dry run compares the shaken files at the path with the
 * original files in their order. If tree shaking removes one of them, the comparison can pair a shaken file with the
 * wrong original file. The text of each shaken file stays correct.
 *
 * If an entrypoint has no rules and no data, this function throws the `BundleException` of [shake].
 */
fun Bundle.shakeDryRun(rego: Rego, vararg entrypoints: String): DryRun {
    val shaken = shake(rego, *entrypoints)
    val modules = modules.map { (name, file) -> DryRunFile(name.value, file.source, shaken.bundle.modules[name]?.source) }
    val dataFiles = dataFiles.flatMap { (name, files) ->
        val shakenFiles = shaken.bundle.dataFiles[name].orEmpty()
        files.mapIndexed { i, file -> DryRunFile(name.value, file.text, shakenFiles.getOrNull(i)?.text) }
    }
    return DryRun(modules + dataFiles, shaken.builtins)
}
