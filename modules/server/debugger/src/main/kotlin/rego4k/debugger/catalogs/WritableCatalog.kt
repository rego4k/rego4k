package rego4k.debugger.catalogs

/**
 * A catalog that can write the files of its bundles, for example the bundles in a directory of the demo. While the page
 * edits a bundle of this catalog, it has the action Save (Ctrl+S): the debugger gives the files that the user changed to
 * [save]. If the bundle is [read-only][readOnly], the page tells why, and it has no action Save. The user can still
 * change, add, rename and delete the files on the page, for example to debug a change.
 */
interface WritableCatalog : BundleCatalog {
    /** Why the page cannot save the files of the bundle [name], for example "a built bundle is read-only", or null if it can. */
    fun readOnly(name: String): String?

    /**
     * Writes the [changes] to the bundle [name]: it writes the file of each [FileChange.Write], and deletes the file of
     * each [FileChange.Delete]. It gives the message for the page, for example `Saved policy.rego.` If a file changed
     * since the page read it (see [FileChange.read]), or if the catalog cannot change a file, this function changes no
     * file and throws a [SaveException] with the message for the page.
     */
    fun save(name: String, changes: List<FileChange>): String
}

/** True if the page can save the files of the bundle [name] of the [catalog]: the catalog can write it, and it is not read-only. */
fun canSave(catalog: BundleCatalog?, name: String): Boolean = name != "" && catalog is WritableCatalog && catalog.readOnly(name) == null
