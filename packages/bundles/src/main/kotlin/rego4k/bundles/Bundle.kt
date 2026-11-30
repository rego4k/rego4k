package rego4k.bundles

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.encoding.JsonReader
import rego4k.values.*
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.invariantSeparatorsPathString
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

/**
 * An OPA bundle: the policy and the data of one deployment. A bundle is a `.tar.gz` file or a directory.
 * The bundle holds these files, at any path:
 * - `*.rego`: the modules.
 * - `data.json`, `data.yaml` or `data.yml`: a data document. The directory of the file is its path in `data`.
 *   For example, the document in `roles/admin/data.json` is `data.roles.admin`.
 * - `.manifest`, at the root: a JSON object, for example with the `revision` and the `roots` of the bundle.
 *
 * rego4k ignores all other files, for example `policy.wasm`. These bundles are not supported, and they cause a
 * [BundleException]: a bundle with v0 Rego, a signed bundle (`.signatures.json`), and a delta bundle (`patch.json`).
 *
 * ```
 * val bundle = Bundle.read(File("bundle.tar.gz").inputStream())
 * val rego = Rego(Builtins.stdlib)
 * val policy = rego.compile(bundle.modules)
 * val allowed = policy.eval("data.authz.allow", input, bundle.data(rego))
 * ```
 */
class Bundle(files: Map<String, String>) {
    /** The text of each file, by path, in the order of the paths. A path has no `/` at the start. */
    val files: Map<String, String> = files.toSortedMap()

    init {
        for (path in this.files.keys) {
            if (path.substringAfterLast('/') == ".signatures.json") throw BundleException("signed bundles are not supported: $path")
            if (path.substringAfterLast('/') == "patch.json") throw BundleException("delta bundles are not supported: $path")
        }
        if (manifest["rego_version"] == Num.ZERO || (manifest["file_rego_versions"] as? Obj)?.entries?.any { it.value == Num.ZERO } == true) {
            throw BundleException("v0 Rego is not supported. rego4k supports only Rego v1")
        }
    }

    /** The `.manifest` file. If the bundle has no manifest, this is an empty object. */
    val manifest: Obj get() = files[MANIFEST]?.let { JsonReader.parse(it) as? Obj ?: throw BundleException("$MANIFEST is not a JSON object") } ?: Obj.EMPTY

    /** The `*.rego` files, by path. Give them to [Rego.compile]. */
    val modules: Map<RegoFileName, RegoFile>
        get() = files.filterKeys { it.endsWith(".rego") }.entries.associate { (path, text) -> RegoFileName(path) to RegoFile(text) }

    /**
     * The data document: the data files, each at the path of its directory.
     * If two files give different values at the same path, this function throws a [BundleException].
     * A YAML file needs the `yaml.unmarshal` builtin in [rego] (`Builtins.yaml`, in `rego4k-yaml`).
     */
    fun data(rego: Rego): Obj = files.entries.filter { isDataFile(it.key) }
        .fold(Obj.EMPTY) { data, (path, text) -> merge(data, dataPath(path), parseData(path, text, rego), path) }

    /** Writes the bundle as a `.tar.gz` file. The same bundle always gives the same bytes. */
    fun write(out: OutputStream) {
        GZIPOutputStream(out).let { gzip ->
            Tar.write(files.mapValues { it.value.toByteArray() }, gzip)
            gzip.finish()
        }
    }

    override fun equals(other: Any?) = other is Bundle && other.files == files
    override fun hashCode() = files.hashCode()

    companion object {
        private const val MANIFEST = ".manifest"
        private val DATA_FILES = setOf("data.json", "data.yaml", "data.yml")

        /** Reads a bundle from a `.tar.gz` file. */
        fun read(input: InputStream): Bundle =
            of(Tar.read(GZIPInputStream(input)).mapKeys { normalize(it.key) }.mapValues { String(it.value) })

        /** Reads a bundle from a directory. */
        fun read(dir: Path): Bundle = Files.walk(dir).use { paths ->
            of(paths.filter { it.isRegularFile() }.toList().associate { dir.relativize(it).invariantSeparatorsPathString to it.readText() })
        }

        /** The bundle of the files that rego4k reads, and the files that it does not support. */
        private fun of(files: Map<String, String>) = Bundle(files.filterKeys { path ->
            val name = path.substringAfterLast('/')
            path == MANIFEST || name.endsWith(".rego") || name in DATA_FILES || name == ".signatures.json" || name == "patch.json"
        })

        /** Removes `/` and `./` at the start of a path in a tar archive. OPA writes paths such as `/data.json`. */
        private fun normalize(path: String) = path.removePrefix("./").removePrefix("/")

        internal fun isDataFile(path: String) = path.substringAfterLast('/') in DATA_FILES

        /** The path in `data` of a data file: the path of its directory. */
        internal fun dataPath(path: String): List<String> = path.split('/').dropLast(1)

        private fun parseData(path: String, text: String, rego: Rego): Value = try {
            if (path.endsWith(".json")) JsonReader.parse(text)
            else rego.evalTerm("yaml.unmarshal(${RegoText.quote(text)})") ?: throw BundleException("$path is not valid YAML")
        } catch (e: JsonReader.JsonError) {
            throw BundleException("$path is not valid JSON: ${e.message}")
        }

        /** [data] with [value] at [path]. Two objects merge. Other values at the same path are a conflict. */
        private fun merge(data: Obj, path: List<String>, value: Value, file: String): Obj =
            mergeValues(data, path.foldRight(value) { key, v -> Obj.of(key to v) }, file, emptyList()) as? Obj
                ?: throw BundleException("$file must hold a JSON object")

        private fun mergeValues(a: Value?, b: Value, file: String, at: List<Value>): Value = when {
            a == null -> b
            a is Obj && b is Obj -> b.entries.fold(a) { acc, (k, v) -> acc.with(k, mergeValues(acc[k], v, file, at + k)) }
            else -> throw BundleException("$file conflicts with other data at ${(listOf<Value>(Str("data")) + at).joinToString(".") { (it as? Str)?.value ?: it.toString() }}")
        }
    }
}
