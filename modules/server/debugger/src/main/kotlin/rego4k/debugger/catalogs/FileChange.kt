package rego4k.debugger.catalogs

import rego4k.debugger.signals.SourceFile

/**
 * A change that the user made on the page to a file of a bundle: the page wrote the file at the path [name], or
 * deleted it. [read] is the [hash][SourceFile.hash] of the file when the page read it, or null if the page added the
 * file. A [WritableCatalog] changes the file only if its file now has the same hash, or if there is no file at the path
 * and [read] is null. Otherwise another editor changed the file since the page read it.
 *
 * A rename on the page is two changes: a [Delete] of the old path and a [Write] of the new path.
 */
sealed interface FileChange {
    val name: String
    val read: String?

    /** The page changed or added the [file]. */
    data class Write(val file: SourceFile, override val read: String?) : FileChange {
        override val name: String get() = file.name
    }

    /** The page deleted the file at the path [name]. The file had the hash [read] when the page read it. */
    data class Delete(override val name: String, override val read: String) : FileChange
}
