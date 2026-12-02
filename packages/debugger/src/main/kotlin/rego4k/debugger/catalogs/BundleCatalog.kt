package rego4k.debugger.catalogs

import rego4k.debugger.signals.SourceFile

/**
 * The bundles of an application that the debugger can open, for example the bundles of a decision server. The page
 * shows the [bundles], and a click opens the [files] of a bundle. This interface is all that the debugger needs from
 * the application, so the debugger does not depend on a server.
 *
 * ```
 * Debugger(rego, catalog = object : BundleCatalog {
 *     override fun bundles() = listOf(CatalogBundle("billing", revision = "42", hash = "6c1f..."))
 *     override fun files(name: String) = if (name == "billing") billingFiles else null
 * })
 * ```
 */
interface BundleCatalog {
    /** The bundles now, in the order that the page shows them. */
    fun bundles(): List<CatalogBundle>

    /**
     * The files of the bundle with the [name], or null if there is no such bundle: the modules, the data files as JSON
     * (see [SourceFile.isData]) and the example inputs (see [SourceFile.isExample]).
     */
    fun files(name: String): List<SourceFile>?
}
