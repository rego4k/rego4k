package rego4k.server.debugger

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.signals.SourceFile
import rego4k.encodings.JsonWriter
import rego4k.server.bundles.HostedBundles

/**
 * The catalog of the debugger from the [bundles] that a server hosts now: the name, the revision and the hash of each
 * bundle, and its files: the modules, the data files and the example inputs. A YAML data file is a JSON data file in
 * the debugger, at the same path.
 */
class ServerCatalog(private val bundles: HostedBundles) : BundleCatalog {
    override fun bundles() = bundles.policies.map { CatalogBundle(it.name.value, it.revision, it.hash, it.bundle.manifest?.exampleEntrypoints.orEmpty()) }

    override fun files(name: String): List<SourceFile>? =
        bundles.policies.firstOrNull { it.name.value == name }?.bundle?.let { sourceFiles(it, bundles.rego) }
}

/**
 * The files of the [bundle] for the debugger: the modules, the data files, the example inputs and their descriptions. A YAML data file is
 * a JSON data file at the same path. [rego] reads the YAML, with the builtin `yaml.unmarshal`.
 */
fun sourceFiles(bundle: Bundle, rego: Rego): List<SourceFile> {
    val modules = bundle.modules.map { (file, module) -> SourceFile(file.value, module.source) }
    val dataFiles = bundle.dataFiles.flatMap { (name, files) ->
        val directory = name.value.substringBeforeLast('/', "")
        files.map { SourceFile((if (directory.isEmpty()) "" else "$directory/") + SourceFile.DATA_FILE, JsonWriter.write(it.document(name, rego)).toString()) }
    }
    val examples = (bundle.exampleInputs + bundle.exampleDescriptions).map { (path, text) -> SourceFile(path, text) }
    return modules + dataFiles + examples
}
