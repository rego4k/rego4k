package rego4k.server.shaking.pages

import rego4k.bundles.errors.BundleException
import rego4k.bundles.shaking.dryruns.DryRun
import rego4k.bundles.shaking.dryruns.KeptRule
import rego4k.bundles.shaking.dryruns.keptRules
import rego4k.bundles.shaking.dryruns.shakeDryRun
import rego4k.bundles.shaking.entrypoints
import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName

/**
 * What the tree shaking page shows in the [state]: the names of the [bundles] of the server, the [entrypoints] of the
 * chosen bundle, the [dryRun] of the entrypoints of the state, and the [keptRules] with the entrypoints that reach each
 * rule. The example entrypoints of the manifest of the bundle (`Manifest.exampleEntrypoints`) come first in
 * [entrypoints]. If the state has no entrypoints, the model uses the first example entrypoint, or else the
 * [defaultEntrypoint] of the bundle, so that the page always shows a dry run. If the bundle has no entrypoint, there is
 * no dry run. If tree shaking fails, for example for an entrypoint with no rules, there is no dry run, and [error] is the
 * message.
 */
class ShakingModel(
    val state: PageState,
    val bundles: List<String>,
    val entrypoints: List<String>,
    val dryRun: DryRun?,
    val keptRules: List<KeptRule>,
    val error: String?,
) {
    companion object {
        /** The model of the [state] with the [hosted] bundles, or null if the server has no bundle with the name of the state. */
        fun of(requested: PageState, hosted: HostedBundles): ShakingModel? {
            val name = runCatching { BundleName(requested.bundle) }.getOrNull() ?: return null
            val bundle = hosted.policy(name)?.bundle ?: return null
            val names = hosted.policies.map { it.name.value }
            val examples = bundle.manifest?.exampleEntrypoints.orEmpty()
            val all = bundle.entrypoints(hosted.rego)
            val entrypoints = (examples + all).distinct()
            val state = if (requested.entrypoints.isEmpty()) requested.copy(entrypoints = listOfNotNull(examples.firstOrNull() ?: defaultEntrypoint(all))) else requested
            if (state.entrypoints.isEmpty()) return ShakingModel(state, names, entrypoints, null, emptyList(), null)
            val shaken = state.entrypoints.toTypedArray()
            return try {
                ShakingModel(state, names, entrypoints, bundle.shakeDryRun(hosted.rego, *shaken), bundle.keptRules(hosted.rego, *shaken), null)
            } catch (e: BundleException) {
                ShakingModel(state, names, entrypoints, null, emptyList(), e.message)
            }
        }

        /**
         * The entrypoint that the page shakes before the user types one: the first rule `allow`, because most policies
         * give their decision there, or else the first entrypoint outside a test package. Null if there is none.
         */
        fun defaultEntrypoint(entrypoints: List<String>): String? =
            entrypoints.firstOrNull { it.endsWith("/allow") } ?: entrypoints.firstOrNull { "_test" !in it }
    }
}
