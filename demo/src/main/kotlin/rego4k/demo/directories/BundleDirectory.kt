package rego4k.demo.directories

import rego4k.bundles.Bundle
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.errors.BundleException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

/**
 * The directory of one bundle of the demo, `<dir>/bundles/<name>`. The bundle has one of two forms:
 * - loose files: the directory `rego/` is an OPA bundle directory, with the modules, the data files
 *   (`data.json`, `data.yaml`) and the `.manifest` at any depth, as `opa build rego` reads them;
 * - a built bundle: the file `bundle.tar.gz`, as `opa build` writes it. The demo cannot change it.
 *
 * In both forms, the directory can have example inputs `examples/<example>.json`, their descriptions in Markdown
 * `examples/<example>.md`, and a `README.md`. A built bundle can
 * also hold them: the examples `examples/<example>.input.json` (see `Bundle.exampleInputs`) and `README.md` at its root.
 * A directory with both forms, with no form, or with a `.rego` file next to `rego/` causes a [DirectoryException].
 */
class BundleDirectory(val path: Path) {
    /** The name of the bundle: the name of the directory. */
    val name: String get() = path.name

    /** True if the bundle is a built bundle, `bundle.tar.gz`. False if it is the directory `rego/`. */
    val isArchive: Boolean
        get() {
            val loose = path.resolve(REGO).isDirectory()
            val archive = path.resolve(ARCHIVE).isRegularFile()
            val stray = path.listDirectoryEntries("*.rego").map { it.name }
            return when {
                loose && archive -> throw DirectoryException("$path has both $REGO/ and $ARCHIVE. Keep one of them.")
                stray.isNotEmpty() -> throw DirectoryException("$path has ${stray.joinToString(", ")} next to $REGO/. Move the .rego files into $REGO/.")
                !loose && !archive -> throw DirectoryException("$path has no $REGO/ and no $ARCHIVE")
                else -> archive
            }
        }

    /** The OPA bundle: the files of `rego/`, or of `bundle.tar.gz`. It does not hold the examples next to it. */
    fun bundle(): Bundle = try {
        if (isArchive) path.resolve(ARCHIVE).inputStream().use { Bundle.read(it) } else Bundle.read(path.resolve(REGO))
    } catch (e: BundleException) {
        throw DirectoryException("$path: ${e.message}")
    }

    /** The text of each example input next to the bundle, `examples/<example>.json`, by the name of the example. */
    fun examples(): Map<String, String> {
        val examples = path.resolve(EXAMPLES)
        if (!examples.isDirectory()) return emptyMap()
        return examples.listDirectoryEntries("*.json").filter { it.isRegularFile() }.sortedBy { it.name }.associate { it.nameWithoutExtension to it.readText() }
    }

    /** The Markdown text of each description of an example input next to the bundle, `examples/<example>.md`, by the name of the example. */
    fun descriptions(): Map<String, String> {
        val examples = path.resolve(EXAMPLES)
        if (!examples.isDirectory()) return emptyMap()
        return examples.listDirectoryEntries("*.md").filter { it.isRegularFile() }.sortedBy { it.name }.associate { it.nameWithoutExtension to it.readText() }
    }

    /** The text of `README.md` next to the bundle, or else at the root of `bundle.tar.gz`, or null if there is none. */
    fun readme(): String? {
        val readme = path.resolve(README)
        if (readme.isRegularFile()) return readme.readText()
        if (!isArchive) return null
        val files = path.resolve(ARCHIVE).inputStream().use { BundleArchive.read(it) }
        return files.firstOrNull { (name, _) -> name.removePrefix("./").removePrefix("/") == README }?.let { String(it.second) }
    }

    /**
     * The modification time and the size of each file below the directory, by its path. If a file changes, the
     * fingerprint changes too. The watch of the demo compares fingerprints to find a bundle that another editor changed.
     */
    fun fingerprint(): Map<Path, Pair<Long, Long>> = Files.walk(path).use { paths ->
        paths.filter { it.isRegularFile() }.toList().associateWith { Files.getLastModifiedTime(it).toMillis() to Files.size(it) }
    }

    /**
     * Makes the files of a new loose bundle in this directory, which must not exist: `rego/policy.rego` with a policy
     * in the package of the [name][BundleDirectory.name], `examples/example.json`, and `README.md`.
     */
    fun create() {
        if (path.exists()) throw DirectoryException("$path already exists")
        val pkg = name.replace('-', '_')
        path.resolve("$REGO/policy.rego").writeAtomically(
            "package $pkg\n\n# The decision of the bundle. Change the rules, then save them in the debugger.\ndefault allow := false\n\nallow if input.user == \"alice\"\n",
        )
        path.resolve("$EXAMPLES/example.json").writeAtomically("{\n  \"user\": \"alice\"\n}\n")
        path.resolve(README).writeAtomically("# $name\n\nA new bundle. Describe its policy here, in the first paragraph.\n")
    }

    companion object {
        /** The directory of a loose bundle, an OPA bundle directory. */
        const val REGO = "rego"

        /** The file of a built bundle. */
        const val ARCHIVE = "bundle.tar.gz"

        /** The directory of the example inputs. */
        const val EXAMPLES = "examples"

        /** The description of the bundle. */
        const val README = "README.md"
    }
}
