package rego4k.server.debugger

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
internal class ServerCatalog(private val bundles: HostedBundles) : BundleCatalog {
    override fun bundles() = bundles.policies.map { CatalogBundle(it.name.value, it.revision, it.hash) }

    override fun files(name: String): List<SourceFile>? {
        val bundle = bundles.policies.firstOrNull { it.name.value == name }?.bundle ?: return null
        val modules = bundle.modules.map { (file, module) -> SourceFile(file.value, module.source) }
        val dataFiles = bundle.dataFiles.flatMap { (name, files) ->
            val directory = name.value.substringBeforeLast('/', "")
            files.map { SourceFile((if (directory.isEmpty()) "" else "$directory/") + SourceFile.DATA_FILE, JsonWriter.write(it.document(name, bundles.rego)).toString()) }
        }
        val examples = bundle.exampleInputs.map { (path, text) -> SourceFile(path, text) }
        return modules + dataFiles + examples
    }
}
