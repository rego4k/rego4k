package rego4k.bundles

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.archives.Tar
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.bundles.files.Manifest
import rego4k.bundles.files.Roots
import rego4k.bundles.files.WasmModule
import rego4k.bundles.files.isExampleDescription
import rego4k.bundles.files.isExampleInput
import rego4k.bundles.files.isRootFile
import rego4k.errors.RegoException
import rego4k.values.*
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Path
import kotlin.io.path.inputStream
import kotlin.io.path.isDirectory

/**
 * An OPA bundle: the policy and the data of one deployment. A bundle is a `.tar.gz` file or a directory.
 * The bundle holds these files, at any path:
 * - `*.rego`: the modules.
 * - `data.json`, `data.yaml` or `data.yml`: a data document. The directory of the file is its path in `data`.
 *   For example, the document in `roles/admin/data.json` is `data.roles.admin`.
 * - `.manifest`, at the root: a JSON object, for example with the `revision` and the `roots` of the bundle.
 * - `policy.wasm`: a wasm module. rego4k does not run it, but it checks the `wasm` entries of the manifest, as OPA does.
 * - `examples/<name>.input.json`, in any directory: an example input (see [exampleInputs]). This is a convention of
 *   rego4k. OPA ignores these files.
 * - `examples/<name>.md`, next to an example input: its description in Markdown (see [exampleDescriptions]). This is
 *   a convention of rego4k too. OPA ignores these files.
 *
 * [read] ignores all other files. These bundles cause a [BundleException]:
 * - A module with v0 Rego, by `rego_version` or `file_rego_versions` of the manifest. rego4k reads only Rego v1.
 * - A signed bundle (`.signatures.json`), because [read] cannot verify it. Use `SignedBundle.read` of `rego4k-bundles-signing`.
 * - A `.signatures.json` file that is not at the root, for example `x/.signatures.json`. `opa build` and OPA with a
 *   verification config reject it. `opa eval -b` ignores it, because it does not verify signatures, and it also ignores
 *   a `.signatures.json` at the root. rego4k does not copy `opa eval`: [read] never ignores a signature, so that a user
 *   does not think that rego4k verified a bundle. Also, OPA warns that such bundles will fail to load in a future release.
 * - A delta bundle (`patch.json`). It is a change to the data of a bundle that a running OPA has. rego4k has no such state.
 *
 * The bundle keeps the original bytes of each file. [write] writes them with no change.
 * A tar archive can have two data files at the same path. As OPA does, the bundle keeps both, and [data] merges them.
 *
 * ```
 * val bundle = Bundle.read(File("bundle.tar.gz").inputStream())
 * val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
 * val policy = bundle.compile(rego)
 * val allowed = policy.eval("data.authz.allow", input, bundle.data(rego))
 * ```
 */
data class Bundle(
    /** The `*.rego` files. To compile them, use [compile]. */
    val modules: Map<RegoFileName, RegoFile> = emptyMap(),
    /** The data files at each path, in the order of the archive. A path has more than one file only if a tar archive has two entries with that path. */
    val dataFiles: Map<DataFileName, List<DataFile>> = emptyMap(),
    val manifest: Manifest? = null,
    /**
     * The `policy.wasm` files at each path in the archive, in the order of the archive. The path has no change: for example `/policy.wasm`
     * (see [BundleArchive]). As in OPA, a path has more than one file only if a tar archive has two entries with that path.
     */
    val wasmModules: Map<String, List<WasmModule>> = emptyMap(),
    /**
     * The text of each example input, at its path: a file `<name>.input.json` in a directory `examples`, for example
     * `billing/examples/large.input.json`. The bundle does not use them. The policy debugger offers them as inputs.
     */
    val exampleInputs: Map<String, String> = emptyMap(),
    /**
     * The Markdown text of each description of an example input, at its path: a file `<name>.md` in a directory
     * `examples`, for example `billing/examples/large.md` for `billing/examples/large.input.json`. The bundle does not
     * use them. The policy debugger shows each one with its example.
     */
    val exampleDescriptions: Map<String, String> = emptyMap(),
) {
    /**
     * The data document: the data files, each at the path of its directory.
     * As in OPA, two objects at the same path merge. If two files give other values at the same path, also two equal values,
     * this function throws a [BundleException].
     * A YAML file needs the `yaml.unmarshal` builtin in [rego] (`Builtins.yaml`, in `rego4k-builtins-yaml`).
     */
    fun data(rego: Rego): Obj = dataFiles.toSortedMap(compareBy { it.value }).entries.fold(Obj.EMPTY) { data, (name, files) ->
        files.fold(data) { merged, file ->
            val document = file.document(name, rego)
            roots.checkData(name.dataPath, document)
            merge(merged, name, document)
        }
    }

    /**
     * Parses and compiles the modules with [rego]. If the package of a module is not under a root of the manifest,
     * this function throws a [BundleException].
     *
     * This function gives the modules to `Rego.compile`. Thus, if [rego] has a cache, the key of a bundle is the key of
     * its modules: the data files, the manifest and the wasm modules do not change the compiled policy. The function
     * checks the packages of the compiled policy (`CompiledPolicy.packages`), so a cache hit does not parse the modules.
     *
     * The errors are the same as the errors of a parse and a check of each module, in the order of the modules, and
     * then a compile. If the compile fails, the function parses and checks the modules. If a module is not under a
     * root, or if it does not parse, the function throws that error. Else it throws the error of the compile.
     */
    fun compile(rego: Rego): Rego.Policy {
        val policy = try {
            rego.compile(modules)
        } catch (e: RegoException) {
            parse(rego)
            throw e
        }
        for ((name, path) in modules.keys.zip(policy.compiled.packages)) roots.checkPackage(name.value, path)
        return policy
    }

    /** Parses each module, and checks that its package is under a root of the manifest. */
    fun parse(rego: Rego): Map<RegoFileName, Module> = modules.mapValues { (name, file) ->
        rego.parser.parseModule(file.source, name.value).also { module -> roots.checkPackage(name.value, module.packagePath()) }
    }

    /** The roots of the manifest. A bundle with no manifest owns the whole data document. */
    val roots: Roots get() = manifest?.roots ?: Roots.ALL

    /** Writes the bundle as a `.tar.gz` file. The same bundle always gives the same bytes. */
    fun write(out: OutputStream) = BundleArchive.write(files(), out)

    /** Writes the files of the bundle as an uncompressed tar archive. The same bundle always gives the same bytes. */
    fun writeTar(out: OutputStream) = Tar.write(files(), out)

    /** The bytes of each file of the bundle, with its path. [of] makes the same bundle from them. */
    fun files(): List<Pair<String, ByteArray>> =
        modules.map { (name, file) -> name.value to file.source.toByteArray() } +
            dataFiles.flatMap { (name, files) -> files.map { name.value to it.text.toByteArray() } } +
            listOfNotNull(manifest?.let { Manifest.FILE_NAME to it.text.toByteArray() }) +
            wasmModules.flatMap { (path, modules) -> modules.map { path to it.bytes } } +
            exampleInputs.map { (path, text) -> path to text.toByteArray() } +
            exampleDescriptions.map { (path, text) -> path to text.toByteArray() }

    companion object {
        /** Reads a bundle from a `.tar.gz` file. A signed bundle causes a [BundleException]: see [of]. */
        @JvmStatic
        fun read(input: InputStream): Bundle = of(BundleArchive.read(input))

        /**
         * Reads a bundle from a directory, or from a `.tar.gz` file if [path] is a file. A signed bundle causes a
         * [BundleException]: see [of].
         */
        @JvmStatic
        fun read(path: Path): Bundle = if (path.isDirectory()) of(BundleArchive.read(path)) else path.inputStream().use(::read)

        /**
         * The bundle of the [files], with their paths. It ignores the files that rego4k does not use, for example `README.md`.
         * The bundle removes `./` and `/` at the start of the path of a module or a data file, but not of a wasm module.
         * A signed bundle (`.signatures.json`) causes a [BundleException], because this function cannot verify it.
         * To read a signed bundle, use `rego4k-bundles-signing`. A delta bundle (`patch.json`) also causes a [BundleException].
         *
         * A path can occur more than one time, because a tar archive can have two entries with the same path. As OPA does,
         * the bundle keeps two data files at the same path. Two modules at the same path cause a [BundleException],
         * as in `opa build`. `opa eval` and the OPA server keep only the last module, because they find a module by its path.
         * rego4k does not copy them, because then a module that is in the bundle has no effect, and no message tells the user.
         */
        @JvmStatic
        fun of(files: List<Pair<String, ByteArray>>): Bundle {
            for ((path, _) in files) {
                if (isRootFile(path, ".signatures.json")) throw BundleException("$path: to read a signed bundle, verify it with rego4k-bundles-signing")
                if (isRootFile(path, "patch.json")) throw BundleException("delta bundles are not supported: $path")
            }
            val manifests = files.filter { (path, _) -> isRootFile(path, Manifest.FILE_NAME) }
            // As OPA does, read the first manifest before the check for a second manifest.
            val manifest = manifests.firstOrNull()?.let { Manifest(String(it.second)) }
            if (manifests.size > 1) throw BundleException("bundle contains multiple manifest files: ${manifests.joinToString(" and ") { "\"${it.first}\"" }}")
            val wasmModules = files.filter { (path, _) -> path.substringAfterLast('/') == WasmModule.FILE_NAME }.groupBy({ it.first }, { WasmModule(it.second) })
            manifest?.checkWasm(wasmModules.keys)
            val modules = files.filter { (path, _) -> path.endsWith(".rego") }.map { (path, bytes) -> normalize(path) to String(bytes) }
            for ((path, _) in modules) {
                if (manifest?.regoVersion(path) == 0L) throw BundleException("v0 Rego is not supported. rego4k supports only Rego v1: $path")
            }
            modules.groupingBy { it.first }.eachCount().entries.firstOrNull { it.value > 1 }?.let { throw BundleException("duplicate module URL: ${it.key}") }
            return Bundle(
                modules = modules.associate { (path, text) -> RegoFileName(path) to RegoFile(text) },
                dataFiles = files.filter { (path, _) -> DataFileName.isDataFile(path) }.groupBy({ DataFileName(normalize(it.first)) }, { DataFile(String(it.second)) }),
                manifest = manifest,
                wasmModules = wasmModules,
                exampleInputs = files.filter { (path, _) -> isExampleInput(normalize(path)) }.associate { (path, bytes) -> normalize(path) to String(bytes) },
                exampleDescriptions = files.filter { (path, _) -> isExampleDescription(normalize(path)) }.associate { (path, bytes) -> normalize(path) to String(bytes) },
            )
        }

        /** The path without `./` and `/` at the start. `opa build` writes paths such as `/data.json`. */
        private fun normalize(path: String) = path.removePrefix("./").removePrefix("/")

        /** [data] with the document of [name] at the path of its directory. Two objects merge. Other values at the same path are a conflict. */
        private fun merge(data: Obj, name: DataFileName, document: Value): Obj {
            val root = name.dataPath.foldRight(document) { key, v -> Obj.of(key to v) } as? Obj ?: throw BundleException("$name must hold a JSON object")
            return mergeValues(data, root, name, emptyList()) as Obj
        }

        private fun mergeValues(a: Value?, b: Value, name: DataFileName, at: List<Value>): Value = when {
            a == null -> b
            a is Obj && b is Obj -> b.entries.fold(a) { acc, (k, v) -> acc.with(k, mergeValues(acc[k], v, name, at + k)) }
            else -> throw BundleException("$name conflicts with other data at ${(listOf<Value>(Str("data")) + at).joinToString(".") { (it as? Str)?.value ?: it.toString() }}")
        }
    }
}

/** The path of the package of the module: `package a.b` is `["a", "b"]`. */
fun Module.packagePath(): List<String> = listOf((pkg.head as Var).name) + pkg.path.map { ((it as Scalar).value as Str).value }
