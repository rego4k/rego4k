package rego4k.cli.opa.sources

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.errors.RegoException
import rego4k.testing.files.PolicyFiles
import java.nio.file.Path
import kotlin.io.path.exists

/**
 * The policy files of a command line, as OPA's loader reads them: the [files] (the paths of `-d`, or the paths of
 * `opa check` and `opa build`) and the [bundles] (`-b`). The loader reads each file and parses each module. Thus a
 * parse error is an error of the load, as in OPA.
 *
 * The modules of a file have the path as the command line gives it, for example `policies/authz.rego`. The modules of
 * a bundle directory start with the path of the directory too.
 */
class PolicySources(val files: List<String>, val bundles: List<String>) {
    /**
     * All the files in one [Bundle]. If there is one bundle and no files, the bundle keeps its manifest. Else the
     * result has no manifest. If a path does not exist, a bundle cannot be read, or a module does not parse, the
     * function throws a [LoadException].
     */
    fun load(rego: Rego): Bundle {
        files.firstOrNull { !Path.of(it).exists() }?.let { throw LoadException.Missing(it, bundle = false) }
        bundles.firstOrNull { !Path.of(it).exists() }?.let { throw LoadException.Missing(it, bundle = true) }
        val parts = listOfNotNull(files.takeIf { it.isNotEmpty() }?.let { paths -> parsed(rego, null) { PolicyFiles.read(*paths.map(Path::of).toTypedArray()) } }) +
            bundles.map { path -> parsed(rego, path) { PolicyFiles.bundle(Path.of(path)) } }
        return parts.singleOrNull() ?: Bundle(
            modules = parts.flatMap { it.modules.entries }.associate { it.key to it.value },
            dataFiles = parts.flatMap { it.dataFiles.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, files) -> files.flatten() },
        )
    }

    /** The bundle that [read] gives, after a parse of each of its modules. [bundle] is the path of `-b`, or null for files. */
    private fun parsed(rego: Rego, bundle: String?, read: () -> Bundle): Bundle = try {
        read().also { it.parse(rego) }
    } catch (e: RegoException) {
        throw LoadException.Parse(bundle, e)
    } catch (e: BundleException) {
        throw LoadException.Unreadable(bundle.orEmpty(), e.message.orEmpty())
    }
}
