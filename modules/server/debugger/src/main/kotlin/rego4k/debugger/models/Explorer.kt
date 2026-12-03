package rego4k.debugger.models

/**
 * The explorer of the files, as in an IDE: a tree of folders with the files in them, in [rows] from the top down. A
 * module is in the folder of its package, and a data file in the folder of its path in the data document. In a replay,
 * the first row is the query. While the page edits, [add] adds a module and [remove] removes the focused file. Else
 * they are null. While the page edits a bundle of a `WritableCatalog`, [save] writes the changed files to the
 * catalog, or [readOnly] tells why the page cannot save the bundle. Else both are null.
 *
 * ```text
 * app/                   FolderRow, depth 0
 *   policy.rego          FileRow, depth 1: package app
 * billing/               FolderRow, depth 0
 *   data.json            FileRow, depth 1: data.billing
 * data.json              FileRow, depth 0: data
 * ```
 */
class Explorer(val rows: List<ExplorerRow>, val add: Action?, val remove: Action?, val save: Action? = null, val readOnly: String? = null)

/** A row of an [Explorer], at its [depth] in the tree, with its [name]. */
sealed interface ExplorerRow {
    val depth: Int
    val name: String
}

/**
 * A folder: a part of a package path. If it is [open], the rows of its folders and its files come below it. [toggle]
 * opens or closes it, or it is null if the folder stays open, for example in a read-only explorer.
 */
class FolderRow(override val depth: Int, override val name: String, val open: Boolean, val toggle: Action?) : ExplorerRow

/**
 * A file of the [kind], with the last part of its path as its [name]. The [focused] file shows in the main pane. A
 * [removed] file is a file that a change removes, for example tree shaking in `rego4k-server-shaking`.
 */
class FileRow(
    override val depth: Int,
    override val name: String,
    val kind: FileKind,
    val focused: Boolean,
    val removed: Boolean,
    val focus: Action,
) : ExplorerRow

/** The kind of a file of the [Explorer]. */
enum class FileKind {
    /** A Rego module. */
    MODULE,

    /** A data file, `data.json`. */
    DATA,

    /** An example input, `examples/<name>.input.json`. */
    EXAMPLE,

    /** The query, in a replay. */
    QUERY,
}

/**
 * The bundles of the catalog of the application, if the debugger has a catalog (see
 * `rego4k.debugger.catalogs.BundleCatalog`). A click on a bundle opens its files.
 */
class Catalog(val bundles: List<CatalogRow>)

/**
 * A bundle of the [Catalog] with its [name], the [revision] of its manifest or null, and its [hash]. The [opened]
 * bundle is the source of the files of the page. [open] opens the bundle.
 */
class CatalogRow(val name: String, val revision: String?, val hash: String, val opened: Boolean, val open: Action)
