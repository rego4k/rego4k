package rego4k.testing.files

import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.bundles.Bundle
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.inputStream
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * The policy files of `opa test`, as OPA's loader reads them, in a [Bundle] for `TestRunner.run`. The name of each
 * module is the name that `opa test` shows in the location of a test.
 */
object PolicyFiles {
    /**
     * The files of `opa test <path>...`, without `--bundle`. Each path is a file or a directory, and the loader reads each
     * file below a directory:
     * - A `.rego` file is a module. Its name is its path, as the path in the argument starts it, for example
     *   `policies/authz_test.rego`.
     * - A `.json`, `.yaml` or `.yml` file is a data file, with any name. Its document is at the path of its directory
     *   below the path in the argument. Thus `policies/users/admins.json` is at `data.users`.
     * - The loader ignores other files, `.manifest` too: the roots of a manifest apply only to a bundle.
     *
     * The result has no manifest.
     */
    fun read(vararg paths: Path): Bundle {
        val modules = LinkedHashMap<RegoFileName, RegoFile>()
        val dataFiles = LinkedHashMap<DataFileName, MutableList<DataFile>>()
        for (root in paths) {
            val files = if (root.isDirectory()) Files.walk(root).use { walk -> walk.filter { it.isRegularFile() }.sorted().toList() } else listOf(root)
            for (file in files) {
                when (file.extension) {
                    "rego" -> modules[RegoFileName(file.toString())] = RegoFile(file.readText())
                    "json", "yaml", "yml" -> {
                        val directory = if (file == root) "" else root.relativize(file).parent?.invariantSeparatorsPathString.orEmpty()
                        val name = DataFileName(if (directory.isEmpty()) "data.${file.extension}" else "$directory/data.${file.extension}")
                        dataFiles.getOrPut(name, ::ArrayList) += DataFile(file.readText())
                    }
                }
            }
        }
        return Bundle(modules = modules, dataFiles = dataFiles)
    }

    /**
     * The bundle of `opa test --bundle <path>`: a directory or a `.tar.gz` file (see `Bundle.read`). The name of a module
     * of a directory starts with the path of the directory, for example `policies/authz_test.rego`. The name of a module
     * of an archive is its path in the archive, with a `/` at its start, as `opa build` writes it: `/authz_test.rego`.
     */
    fun bundle(path: Path): Bundle {
        val bundle = if (path.isDirectory()) Bundle.read(path) else path.inputStream().use(Bundle::read)
        val modules = bundle.modules.mapKeys { (name, _) -> RegoFileName(if (path.isDirectory()) path.resolve(name.value).toString() else "/${name.value}") }
        return bundle.copy(modules = modules)
    }
}
