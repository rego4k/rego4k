package rego4k.bundles.files

import rego4k.bundles.errors.BundleException
import rego4k.bundles.gojson.GoStruct
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.values.*

/**
 * The text of the `.manifest` file of a bundle: a JSON object, for example `{"revision": "r1", "roots": ["authz"]}`.
 * The bundle keeps the original text, so a bundle that rego4k writes again has the same manifest bytes.
 *
 * OPA reads the manifest into a Go struct (see [GoStruct]), and so does this class. Thus each field must have the
 * type of OPA, a key selects a field without case, and other keys have no effect. The text after the JSON object
 * has no effect. If the manifest is not valid, the constructor throws a [BundleException].
 */
@JvmInline
value class Manifest(val text: String) {
    init {
        read {
            string("revision")
            bool("generated")
            obj("metadata")
            structs("wasm", "bundle.WasmResolver")?.forEach { wasm ->
                wasm.string("entrypoint")
                wasm.string("module")
                wasm.structs("annotations", "*ast.Annotations")
            }
            strings("roots")
            ints("file_rego_versions")
            intPointer("rego_version")
        }
        roots
        read { intPointer("rego_version") }?.let { checkRegoVersion(it, "manifest has unknown rego-version $it") }
        fileRegoVersions.forEach { (pattern, version) -> checkRegoVersion(version, "manifest has unknown rego-version $version for file '$pattern'") }
    }

    /** The `revision` of the manifest, or null if it has none. */
    val revision: String?
        get() = read { string("revision") }

    /**
     * The example entrypoints of the bundle: the strings of the array `entrypoints` in the `metadata` of the manifest,
     * in their order, for example `{"metadata": {"entrypoints": ["httpapi/authz/decision", "httpapi/authz/allow"]}}`.
     * An entrypoint has the form of `opa build -e`. This is a convention of rego4k: OPA keeps the `metadata` and does
     * not read it. The policy debugger and the tree shaking page offer these entrypoints first, and use the first one
     * as the default. Empty if the manifest has none. An item that is not a string has no effect.
     */
    val exampleEntrypoints: List<String>
        get() = ((value["metadata"] as? Obj)?.get("entrypoints") as? Arr)?.mapNotNull { (it as? Str)?.value } ?: emptyList()

    /** The `roots` of the manifest. If it has none, the bundle owns the whole data document: [Roots.ALL]. */
    val roots: Roots
        get() = read { strings("roots") }?.let { roots -> Roots(roots.map { root -> root.split('/').filter { it.isNotEmpty() } }) } ?: Roots.ALL

    /**
     * The Rego version of the module at [path], for example `authz/policy.rego`: the version of the first pattern of
     * `file_rego_versions` that matches `/` and [path], in the order of the patterns. Else `rego_version`, else null.
     */
    fun regoVersion(path: String): Long? =
        fileRegoVersions.entries.firstOrNull { (pattern, _) -> globRegex(pattern).matches("/$path") }?.value ?: read { intPointer("rego_version") }

    /**
     * Checks the `wasm` entries of the manifest, as OPA does when it reads a bundle. Each entry has an `entrypoint`
     * and a `module`, for example `{"entrypoint": "authz/allow", "module": "/policy.wasm"}`.
     * - The `module` must be in [modules], the paths of the wasm modules of the bundle (see `BundleArchive`).
     * - The `entrypoint` must be under a root, and only one entry can have it.
     * - Each `%` in the `entrypoint` must start a URL escape, for example `%2F`.
     *
     * If an entry is not valid, this function throws a [BundleException], with the message of OPA.
     */
    fun checkWasm(modules: Set<String>) {
        val entries = read { structs("wasm", "bundle.WasmResolver")?.map { it.string("entrypoint").orEmpty() to it.string("module").orEmpty() } }.orEmpty()
        val entrypoints = mutableSetOf<String>()
        for ((entrypoint, module) in entries) {
            if (module !in modules) throw BundleException("manifest references wasm module '$module' but the module file does not exist")
            if (!roots.contain(entrypoint.split('/'))) throw BundleException("manifest roots $roots do not permit '$entrypoint' entrypoint for wasm module '$module'")
            if (!entrypoints.add(entrypoint)) throw BundleException("entrypoint '$entrypoint' cannot be used by more than one wasm module")
        }
        for ((entrypoint, _) in entries) checkEscapes(entrypoint)
    }

    /** The `entrypoint` of each `wasm` entry, for example `authz/allow`. */
    val wasmEntrypoints: List<String>
        get() = read { structs("wasm", "bundle.WasmResolver")?.map { it.string("entrypoint").orEmpty() } }.orEmpty()

    /** The `wasm` member of the manifest, or null if it has none. As in OPA, the key can have any case, for example `Wasm`. */
    val wasm: Value? get() = value.entries.lastOrNull { isWasm(it.key) }?.value

    /**
     * The manifest with [wasm] as its `wasm` member. If [wasm] is null, the manifest has no `wasm` member.
     * The function writes the JSON again, with the keys in order, as `JsonWriter` does:
     * ```
     * Manifest("""{"wasm": [], "revision": "r1"}""").withWasm(null).text  // {"revision":"r1"}
     * ```
     */
    fun withWasm(wasm: Value?): Manifest {
        val others = value.entries.filterNot { isWasm(it.key) }.map { it.key to it.value }
        return Manifest(JsonWriter.write(Obj(others + listOfNotNull(wasm?.let { Str("wasm") to it }))).toString())
    }

    /** The manifest as a JSON object. */
    val value: Obj get() = JsonReader.parseFirst(text) as? Obj ?: Obj.EMPTY

    private val fileRegoVersions: Map<String, Long> get() = read { ints("file_rego_versions") }.orEmpty().toSortedMap()

    /** Reads the manifest as OPA reads it into its Go struct, and gives the result of [fields] for it. */
    private fun <T> read(fields: GoStruct.() -> T): T = try {
        GoStruct.read(text, "bundle.Manifest", fields)
    } catch (e: JsonReader.JsonError) {
        throw BundleException("bundle load failed on manifest decode: ${e.message}", e)
    } catch (e: BundleException) {
        throw BundleException("bundle load failed on manifest decode: ${e.message}", e)
    }

    companion object {
        const val FILE_NAME = ".manifest"

        /**
         * Throws a [BundleException] if a name of [entrypoint] has a `%` without two hex digits after it.
         * OPA reads each name between two `/` with Go's `url.PathUnescape`. The message shows the bad escape, as Go does.
         */
        private fun checkEscapes(entrypoint: String) {
            for (name in entrypoint.trim('/').split('/')) {
                val bad = BAD_ESCAPE.find(name) ?: continue
                throw BundleException("failed to parse wasm module entrypoint '$entrypoint': invalid URL escape \"${name.substring(bad.range.first).take(3)}\"")
            }
        }

        /** True if [key] selects the field `wasm` of OPA's struct. As in Go, the case of the key has no effect. */
        private fun isWasm(key: Value) = (key as Str).value.equals("wasm", ignoreCase = true)

        private val BAD_ESCAPE = Regex("%(?![0-9A-Fa-f]{2})")

        private fun checkRegoVersion(version: Long, message: String) {
            if (version !in 0..2) throw BundleException(message)
        }

        /**
         * The regex of a pattern of `file_rego_versions`, in the syntax of the Go library `gobwas/glob` with no separators:
         * `*` matches any text, `/` too. `?` matches one character. `[a-z]`, `[!a-z]` and `{a,b}` have their usual meaning.
         * `\` escapes the next character.
         */
        private fun globRegex(pattern: String): Regex {
            val regex = StringBuilder()
            var i = 0
            var braces = 0
            while (i < pattern.length) {
                when (val c = pattern[i]) {
                    '*' -> regex.append(".*")
                    '?' -> regex.append('.')
                    '\\' -> if (i + 1 < pattern.length) regex.append(Regex.escape(pattern[++i].toString()))
                    '[' -> {
                        val end = pattern.indexOf(']', i + 1).takeIf { it > i + 1 } ?: throw BundleException("failed to compile glob pattern $pattern")
                        val set = pattern.substring(i + 1, end)
                        regex.append('[').append(if (set.startsWith('!')) "^" + set.drop(1).replace("\\", "\\\\") else set.replace("\\", "\\\\")).append(']')
                        i = end
                    }
                    '{' -> { braces++; regex.append("(?:") }
                    '}' -> if (braces > 0) { braces--; regex.append(')') } else regex.append("\\}")
                    ',' -> regex.append(if (braces > 0) "|" else ",")
                    else -> regex.append(Regex.escape(c.toString()))
                }
                i++
            }
            if (braces > 0) throw BundleException("failed to compile glob pattern $pattern")
            return Regex(regex.toString(), RegexOption.DOT_MATCHES_ALL)
        }
    }
}
