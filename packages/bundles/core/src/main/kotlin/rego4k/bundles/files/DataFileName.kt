package rego4k.bundles.files

import rego4k.bundles.errors.BundleException

/**
 * The path of a data file in a bundle: `data.json`, `data.yaml` or `data.yml` in any directory.
 * For example, `roles/admin/data.json`.
 */
@JvmInline
value class DataFileName(val value: String) {
    init {
        if (value.substringAfterLast('/') !in NAMES) throw BundleException("$value is not the name of a data file")
    }

    /**
     * The path in `data` of the document in the file: the path of its directory. `roles/admin/data.json` gives `["roles", "admin"]`.
     * As OPA does, the function cleans the directory (`a//./b/../c` is `a/c`), then removes each `/` and `.` at its start.
     * Thus `.hidden/data.json` gives `["hidden"]`.
     */
    val dataPath: List<String>
        get() = cleanPath(value.substringBeforeLast('/', "")).trimStart('/', '.').let { if (it.isEmpty()) emptyList() else it.split('/') }

    /** True for `data.json`, false for `data.yaml` and `data.yml`. */
    val isJson: Boolean get() = value.endsWith(".json")

    override fun toString() = value

    companion object {
        private val NAMES = setOf("data.json", "data.yaml", "data.yml")

        /** True if a file at [path] is a data file. */
        fun isDataFile(path: String) = path.substringAfterLast('/') in NAMES
    }
}
