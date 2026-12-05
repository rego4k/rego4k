package rego4k.debugger.catalogs

/**
 * A bundle of a [BundleCatalog]: its [name], the revision of its manifest, if it has one, and its [hash]. The
 * [entrypoints] are the example entrypoints of the bundle, for example `httpapi/authz/decision`, in the form of
 * `opa build -e` (see `Manifest.exampleEntrypoints` of `rego4k-bundles-core`). The debugger offers them first, and the
 * first one is the query of the bundle when the page opens it.
 */
data class CatalogBundle @JvmOverloads constructor(val name: String, val revision: String?, val hash: String, val entrypoints: List<String> = emptyList())
