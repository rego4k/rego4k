package rego4k

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText

// The sources of a policy, for `Rego.compile`: the module files at some paths, or the texts of modules with their names.

/**
 * Compiles the modules at [paths]. A path is a module file, or a directory. Each `.rego` file below a directory is a
 * module, in the order of the paths. The name of a module is its path, as the path in the argument starts it, for
 * example `policies/authz.rego`. This is how `opa eval -d <path>` names a module.
 *
 * ```
 * val policy = Rego.standard(Re2Engine).compile(Path.of("policies"))
 * ```
 */
fun Rego.compile(vararg paths: Path): Rego.Policy =
    compile(paths.flatMap(::regoFiles).associate { RegoFileName(it.toString()) to RegoFile(it.readText()) })

/**
 * Compiles [modules]: the name of each module to its source text. The two types keep a call from the exchange of the
 * name and the source.
 *
 * ```
 * val policy = Rego.standard(Re2Engine).compile(RegoFileName("authz.rego") to RegoFile(source))
 * ```
 */
fun Rego.compile(vararg modules: Pair<RegoFileName, RegoFile>): Rego.Policy = compile(modules.toMap())

/** The module files at [path]: [path] itself if it is a file, or each `.rego` file below the directory, in order. */
private fun regoFiles(path: Path): List<Path> =
    if (!path.isDirectory()) listOf(path)
    else Files.walk(path).use { files -> files.filter { it.isRegularFile() && it.extension == "rego" }.sorted().toList() }
