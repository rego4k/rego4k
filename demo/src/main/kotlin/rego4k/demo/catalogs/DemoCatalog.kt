package rego4k.demo.catalogs

import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.catalogs.FileChange
import rego4k.debugger.catalogs.SaveException
import rego4k.debugger.catalogs.WritableCatalog
import rego4k.debugger.signals.SourceFile
import rego4k.demo.directories.BundleDirectory
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.directories.DirectoryException
import rego4k.demo.directories.inside
import rego4k.demo.directories.writeAtomically
import rego4k.server.bundles.HostedBundles
import rego4k.server.debugger.sourceFiles
import rego4k.signing.verifier.bundles.BundleName
import kotlin.io.path.deleteIfExists

/**
 * The bundles of the [directory] for the pages and the debugger of the demo, and the link to the decision server: each
 * change of a bundle reloads it in the hosted [bundles].
 *
 * The catalog reads the files from the disk at each request, so the pages show the text of a file that another editor
 * changed, also if it does not compile. The files of a bundle are the files of the OPA bundle, as the debugger shows
 * them (see `sourceFiles`), and the examples next to it, `examples/<example>.json`. These have the path
 * `examples/<example>.input.json` on the page, as an example input of a bundle. Their descriptions
 * `examples/<example>.md` have the same path on the page.
 *
 * [save] writes a file of the page to the file that the page read, or for a new file, below `rego/`. A new example
 * input `examples/<example>.input.json` goes to `examples/<example>.json`. A deleted file of the page deletes the file
 * that the page read.
 */
class DemoCatalog(private val directory: DemoDirectory, private val bundles: HostedBundles) : WritableCatalog {
    override fun bundles(): List<CatalogBundle> = directory.bundles().mapNotNull { bundle ->
        try {
            bundle.bundle().let { CatalogBundle(bundle.name, it.manifest?.revision, it.hash(RevisionHashTreatment.INCLUDED).hex, it.manifest?.exampleEntrypoints.orEmpty()) }
        } catch (_: DirectoryException) {
            null
        }
    }

    override fun files(name: String): List<SourceFile>? = directory.bundle(name)?.let { files(it, it.bundle()) }

    /** The files of the [directory] with the OPA [bundle] in it, as the page shows them. */
    fun files(directory: BundleDirectory, bundle: Bundle): List<SourceFile> {
        val inside = sourceFiles(bundle, bundles.rego)
        val outside = directory.examples().map { (name, text) -> SourceFile("${SourceFile.EXAMPLES}/$name${SourceFile.EXAMPLE_SUFFIX}", text) } +
            directory.descriptions().map { (name, text) -> SourceFile("${SourceFile.EXAMPLES}/$name${SourceFile.DESCRIPTION_SUFFIX}", text) }
        inside.map { it.name }.intersect(outside.map { it.name }.toSet()).firstOrNull()?.let {
            throw DirectoryException("${directory.path} has the example ${it.removePrefix("examples/").removeSuffix(SourceFile.EXAMPLE_SUFFIX)} in its bundle and next to it. Keep one of them.")
        }
        return inside + outside
    }

    override fun readOnly(name: String): String? = try {
        val bundle = directory.bundle(name)
        when {
            !directory.writable -> "The built-in bundles of the demo are read-only."
            bundle == null -> "The demo has no bundle $name."
            bundle.isArchive -> "The bundle is ${BundleDirectory.ARCHIVE}, and the demo cannot change it. Change its sources, and build it again."
            else -> null
        }
    } catch (e: DirectoryException) {
        e.message
    }

    /**
     * Writes and deletes the files of the [changes] in the bundle [name], and then reloads the bundle in the decision
     * server. If a file changed on the disk since the page read it, or if a path is not inside the bundle, it changes no
     * file.
     */
    @Synchronized
    override fun save(name: String, changes: List<FileChange>): String = try {
        readOnly(name)?.let { throw SaveException(it) }
        val directory = directory.bundle(name) ?: throw SaveException("The demo has no bundle $name.")
        val bundle = directory.bundle()
        val now = files(directory, bundle)
        val paths = changes.map { change ->
            val path = path(bundle, change.name)
            if (now.firstOrNull { it.name == change.name }?.hash != change.read) {
                throw SaveException(
                    if (change.read == null) "$path already exists. Give the file another name."
                    else "$path changed on the disk since the page read it. Open the bundle again to see the change, then make your change again.",
                )
            }
            if (path.endsWith(".yaml") || path.endsWith(".yml")) throw SaveException("The demo cannot save the YAML data file $path. Change it in another editor.")
            path to directory.path.inside(path)
        }
        for ((change, path) in changes.zip(paths)) {
            when (change) {
                is FileChange.Write -> path.second.writeAtomically(change.file.text)
                is FileChange.Delete -> path.second.deleteIfExists()
            }
        }
        val (written, deleted) = changes.zip(paths.map { it.first }).partition { it.first is FileChange.Write }
        listOfNotNull(
            "Saved ${written.joinToString(", ") { it.second }}.".takeIf { written.isNotEmpty() },
            "Deleted ${deleted.joinToString(", ") { it.second }}.".takeIf { deleted.isNotEmpty() },
        ).joinToString(" ") +(reload(directory)?.let { " The decision server keeps the last policy of the bundle: $it" } ?: "")
    } catch (e: DirectoryException) {
        throw SaveException(e.message!!)
    }

    /**
     * Makes a new bundle with the [name] in the directory (see [DemoDirectory.create]), and hosts it. It gives the error
     * of the decision server, or null if the server hosts the bundle.
     */
    @Synchronized
    fun create(name: String): String? = reload(directory.create(name))

    /**
     * Reads the bundle of the [directory] again in the decision server, or hosts it if it is new. It gives the error,
     * or null if the server has the new policy. If there is an error, the server keeps the last policy of the bundle.
     */
    fun reload(directory: BundleDirectory): String? = try {
        val name = BundleName(directory.name)
        if (bundles.policy(name) == null) bundles.host(name, directory::bundle) else bundles.reload(name)
        null
    } catch (e: Exception) {
        "${directory.path}: ${e.message}"
    }
}

/**
 * The path in the directory of the bundle of the page file [name]: the file of the [bundle] that the page shows at this
 * name, or the file of a new example input or description, or a file below `rego/`.
 */
private fun path(bundle: Bundle, name: String): String {
    val file = SourceFile(name, "")
    val directory = name.substringBeforeLast('/', "")
    return when {
        file.isExample && directory == SourceFile.EXAMPLES && name !in bundle.exampleInputs ->
            "${BundleDirectory.EXAMPLES}/${file.exampleName}.json"
        file.isExampleDescription && directory == SourceFile.EXAMPLES && name !in bundle.exampleDescriptions ->
            "${BundleDirectory.EXAMPLES}/${file.exampleName}${SourceFile.DESCRIPTION_SUFFIX}"
        file.isData -> "${BundleDirectory.REGO}/" + (bundle.dataFiles.keys.firstOrNull { it.value.substringBeforeLast('/', "") == directory }?.value ?: name)
        else -> "${BundleDirectory.REGO}/$name"
    }
}
