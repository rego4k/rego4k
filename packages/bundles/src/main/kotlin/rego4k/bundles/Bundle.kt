package rego4k.bundles

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.bundles.archives.Tar
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.bundles.files.Manifest
import rego4k.bundles.files.Roots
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
 * [read] ignores all other files, for example `policy.wasm`. These bundles are not supported, and they cause a
 * [BundleException]: a bundle with v0 Rego, a signed bundle (`.signatures.json`), and a delta bundle (`patch.json`).
 *
 * The bundle keeps the original text of each file. [write] writes it with no change.
 *
 * ```
 * val bundle = Bundle.read(File("bundle.tar.gz").inputStream())
 * val rego = Rego(Builtins.stdlib)
 * val policy = bundle.compile(rego)
 * val allowed = policy.eval("data.authz.allow", input, bundle.data(rego))
 * ```
 */
data class Bundle(
    /** The `*.rego` files. To compile them, use [compile]. */
    val modules: Map<RegoFileName, RegoFile> = emptyMap(),
    val dataFiles: Map<DataFileName, DataFile> = emptyMap(),
    val manifest: Manifest? = null,
) {
    /**
     * The data document: the data files, each at the path of its directory.
     * If two files give different values at the same path, this function throws a [BundleException].
     * A YAML file needs the `yaml.unmarshal` builtin in [rego] (`Builtins.yaml`, in `rego4k-yaml`).
     */
    fun data(rego: Rego): Obj = dataFiles.toSortedMap(compareBy { it.value }).entries.fold(Obj.EMPTY) { data, (name, file) ->
        val document = file.document(name, rego)
        roots.checkData(name.dataPath, document)
        merge(data, name, document)
    }

    /**
     * Parses and compiles the modules with [rego]. If the package of a module is not under a root of the manifest,
     * this function throws a [BundleException].
     */
    fun compile(rego: Rego): Rego.Policy = rego.compileModules(parse(rego).values.toList())

    /** Parses each module, and checks that its package is under a root of the manifest. */
    internal fun parse(rego: Rego): Map<RegoFileName, Module> = modules.mapValues { (name, file) ->
        rego.parse(name, file).also { module -> roots.checkPackage(name.value, module.packagePath()) }
    }

    /** The roots of the manifest. A bundle with no manifest owns the whole data document. */
    val roots: Roots get() = manifest?.roots ?: Roots.ALL

    /** Writes the bundle as a `.tar.gz` file. The same bundle always gives the same bytes. */
    fun write(out: OutputStream) {
        GZIPOutputStream(out).let { gzip ->
            writeTar(gzip)
            gzip.finish()
        }
    }

    /** Writes the files of the bundle as an uncompressed tar archive. The same bundle always gives the same bytes. */
    internal fun writeTar(out: OutputStream) {
        val files = modules.entries.associate { (name, file) -> name.value to file.source } +
            dataFiles.entries.associate { (name, file) -> name.value to file.text } +
            listOfNotNull(manifest?.let { Manifest.FILE_NAME to it.text })
        Tar.write(files.mapValues { it.value.toByteArray() }, out)
    }

    companion object {
        /** Reads a bundle from a `.tar.gz` file. */
        fun read(input: InputStream): Bundle =
            of(Tar.read(GZIPInputStream(input)).mapKeys { normalize(it.key) }.mapValues { String(it.value) })

        /** Reads a bundle from a directory. */
        fun read(dir: Path): Bundle = Files.walk(dir).use { paths ->
            of(paths.filter { it.isRegularFile() }.toList().associate { dir.relativize(it).invariantSeparatorsPathString to it.readText() })
        }

        /** The bundle of the files at their paths. It ignores the files that are not part of a bundle for rego4k. */
        internal fun of(files: Map<String, String>): Bundle {
            for (path in files.keys) {
                val name = path.substringAfterLast('/')
                if (name == ".signatures.json") throw BundleException("signed bundles are not supported: $path")
                if (name == "patch.json") throw BundleException("delta bundles are not supported: $path")
            }
            return Bundle(
                modules = files.filterKeys { it.endsWith(".rego") }.entries.associate { (path, text) -> RegoFileName(path) to RegoFile(text) },
                dataFiles = files.filterKeys { DataFileName.isDataFile(it) }.entries.associate { (path, text) -> DataFileName(path) to DataFile(text) },
                manifest = files[Manifest.FILE_NAME]?.let { Manifest(it) },
            )
        }

        /** Removes `/` and `./` at the start of a path in a tar archive. OPA writes paths such as `/data.json`. */
        private fun normalize(path: String) = path.removePrefix("./").removePrefix("/")

        /** [data] with the document of [name] at the path of its directory. Two objects merge. Other values at the same path are a conflict. */
        private fun merge(data: Obj, name: DataFileName, document: Value): Obj =
            mergeValues(data, name.dataPath.foldRight(document) { key, v -> Obj.of(key to v) }, name, emptyList()) as? Obj
                ?: throw BundleException("$name must hold a JSON object")

        private fun mergeValues(a: Value?, b: Value, name: DataFileName, at: List<Value>): Value = when {
            a == null -> b
            a is Obj && b is Obj -> b.entries.fold(a) { acc, (k, v) -> acc.with(k, mergeValues(acc[k], v, name, at + k)) }
            else -> throw BundleException("$name conflicts with other data at ${(listOf<Value>(Str("data")) + at).joinToString(".") { (it as? Str)?.value ?: it.toString() }}")
        }
    }
}

/** The path of the package of the module: `package a.b` is `["a", "b"]`. */
internal fun Module.packagePath(): List<String> = listOf((pkg.head as Var).name) + pkg.path.map { ((it as Scalar).value as Str).value }
