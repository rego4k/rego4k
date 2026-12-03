package rego4k.opa.capabilities

import rego4k.bundles.Bundle

/** The build of a Rego bundle, as `opa build -b .` does it. */
interface BundleBuilding {
    /**
     * The bundle that `opa build -b .` builds from [bundle]: the same modules, all the data in one file `data.json`, and
     * a manifest with `rego_version` 1. The manifest keeps the revision, the roots and the metadata of [bundle]. If
     * [bundle] has no manifest, the revision is `""` and the roots are `[""]`. If the modules do not compile, the
     * function throws an [rego4k.opa.OpaException].
     */
    fun build(bundle: Bundle): Bundle
}
