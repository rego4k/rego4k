package rego4k.debugger.catalogs

/** A bundle of a [BundleCatalog]: its [name], the revision of its manifest, if it has one, and its [hash]. */
data class CatalogBundle(val name: String, val revision: String?, val hash: String)
