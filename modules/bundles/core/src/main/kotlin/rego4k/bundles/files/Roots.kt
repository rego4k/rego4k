package rego4k.bundles.files

import rego4k.bundles.errors.BundleException
import rego4k.values.*

/**
 * The roots of a bundle: the paths in `data` that the bundle owns. The manifest gives them as `"roots": ["authz", "lib/roles"]`.
 * A manifest with no roots has one root, `""`, which is the whole data document.
 *
 * Each package and each data path of the bundle must be under a root:
 * ```
 * {"roots": ["authz"]}
 * package authz.rules       # permitted: authz.rules is under the root authz
 * package lib               # not permitted
 * {"authz": {"x": 1}}       # data.json: permitted
 * {"x": 1}                  # data.json: not permitted, because data.x is not under a root
 * ```
 * A data path above a root is permitted if it holds an object, so that the data can get to the root.
 */
class Roots(val paths: List<List<String>>) {
    init {
        for ((i, a) in paths.withIndex()) for (b in paths.drop(i + 1)) {
            if (a.startsWith(b) || b.startsWith(a)) throw BundleException("manifest has overlapped roots: ${text(a)} and ${text(b)}")
        }
    }

    /** True if [path] is a root or is below a root. */
    fun contain(path: List<String>) = paths.any { path.startsWith(it) }

    /** Throws a [BundleException] if the package [path] of the module [name] is not under a root. */
    fun checkPackage(name: String, path: List<String>) {
        if (!contain(path)) throw BundleException("manifest roots $this do not permit 'package ${path.joinToString(".")}' in module '$name'")
    }

    /** Throws a [BundleException] if a part of [document], at the path [at] in `data`, is not under a root. */
    fun checkData(at: List<String>, document: Value) {
        if (contain(at)) return
        if (document is Obj && paths.any { it.startsWith(at) }) {
            document.entries.forEach { (key, value) -> checkData(at + ((key as? Str)?.value ?: key.toString()), value) }
            return
        }
        throw BundleException("manifest roots $this do not permit data at path '/${at.joinToString("/")}'")
    }

    override fun toString() = paths.joinToString(" ", "[", "]") { it.joinToString("/") }

    private fun text(path: List<String>) = "'${path.joinToString("/")}'"

    private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix

    companion object {
        /** The roots of a bundle with no `roots` in its manifest: the whole data document. */
        val ALL = Roots(listOf(emptyList()))
    }
}
