package rego4k.demo.directories

import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * The directory of the demo: each directory below `bundles/` is a bundle (see [BundleDirectory]). A name that starts
 * with `.` is not a bundle, for example `.git`. The bundle `bundles/default` is the default bundle of the server.
 *
 * ```text
 * <root>/bundles/payments/rego/payments/policy.rego
 * <root>/bundles/payments/rego/payments/data.json
 * <root>/bundles/payments/examples/large.json
 * <root>/bundles/payments/README.md
 * <root>/bundles/legacy/bundle.tar.gz
 * ```
 *
 * If the directory is not [writable], for example the built-in bundles in the image of the demo, the pages cannot
 * change its files.
 */
class DemoDirectory(val root: Path, val writable: Boolean) {
    private val bundles = root.resolve("bundles")

    init {
        if (!bundles.isDirectory()) throw DirectoryException("$root has no directory bundles/")
    }

    /**
     * The bundles: `default` first, then the others in the order of their names. A directory whose name is not a bundle
     * name causes a [DirectoryException], because the server cannot host it.
     */
    fun bundles(): List<BundleDirectory> = bundles.listDirectoryEntries().filter { it.isDirectory() && !it.name.startsWith(".") }.sortedWith(compareBy({ it.name != HostedBundles.DEFAULT.value }, { it.name })).map { path ->
        try {
            BundleName(path.name)
        } catch (e: IllegalArgumentException) {
            throw DirectoryException("$path: ${e.message}")
        }
        BundleDirectory(path)
    }

    /** The bundle with the [name], or null if there is no such directory. */
    fun bundle(name: String): BundleDirectory? = bundles().firstOrNull { it.name == name }

    /**
     * Makes a new loose bundle with the [name] (see [BundleDirectory.create]). The name is lower-case letters, digits and
     * `-`, with a letter first, so that it is a bundle name and a part of the package of its policy. If the name is not
     * correct, or the bundle exists, this function throws a [DirectoryException].
     */
    fun create(name: String): BundleDirectory {
        if (!writable) throw DirectoryException("The bundles of the demo are read-only. Start the demo with a directory to make bundles.")
        if (!NEW_NAME.matches(name)) throw DirectoryException("The name '$name' is not 1 to 64 lower-case letters, digits and '-', with a letter first.")
        return BundleDirectory(bundles.inside(name)).also { it.create() }
    }

    private companion object {
        val NEW_NAME = Regex("[a-z][a-z0-9-]{0,63}")
    }
}
