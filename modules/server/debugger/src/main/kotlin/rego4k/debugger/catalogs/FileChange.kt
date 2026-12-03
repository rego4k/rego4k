package rego4k.debugger.catalogs

import rego4k.debugger.signals.SourceFile

/**
 * A [file] that the user changed or added on the page. [read] is the [hash][SourceFile.hash] of the file when the page
 * read it, or null if the page added the file. A [WritableCatalog] writes the file only if its file now has the same
 * hash, or if there is no file at the path and [read] is null. Otherwise another editor changed the file since the
 * page read it.
 */
data class FileChange(val file: SourceFile, val read: String?)
