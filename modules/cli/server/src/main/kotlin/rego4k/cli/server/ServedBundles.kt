package rego4k.cli.server

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.cli.flags.UsageException
import rego4k.cli.opa.sources.PolicySources
import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName
import java.nio.file.Path

/**
 * The bundles that `rego4k run --server` serves, from the [paths] of the command line, with the engine [rego]:
 * - Without `--bundle`, the [paths] are policy files and directories, as OPA's loader reads them (see [PolicySources]).
 *   They make the default bundle.
 * - With `--bundle` ([bundles] is true), each path is a bundle: a directory or a `.tar.gz` file (see `Bundle.read`). A
 *   path with no name is the default bundle, at OPA's paths such as `/v1/data`. A path `<name>=<path>` is a bundle with
 *   the name, at `/bundles/<name>/v1/data`. The names of the files are the names in the bundle, so the hash of a signed
 *   decision is the hash of the bundle.
 *
 * Without paths, the default bundle is empty. OPA puts the documents of all its bundles in one tree. rego4k serves one
 * default bundle, so two paths with no name are an error.
 */
class ServedBundles(private val paths: List<String>, private val bundles: Boolean) {
    init {
        if (!bundles && paths.any { '=' in it }) throw UsageException("a bundle with a name, <name>=<path>, needs --bundle")
        if (bundles && paths.count { '=' !in it } > 1) throw UsageException("rego4k serves one default bundle: give the other bundles a name, <name>=<path>")
    }

    /** The bundles, read one time now. Each reload reads the files again. If a bundle cannot be read or compiled, this function throws the error. */
    fun host(rego: Rego): HostedBundles {
        if (!bundles) {
            val sources = PolicySources(paths, emptyList())
            return HostedBundles(rego, { sources.load(rego) })
        }
        val (named, default) = paths.partition { '=' in it }
        return HostedBundles(
            rego,
            { default.singleOrNull()?.let { Bundle.read(Path.of(it)) } ?: Bundle() },
            named.associate { BundleName(it.substringBefore('=')) to { Bundle.read(Path.of(it.substringAfter('='))) } },
        )
    }
}
