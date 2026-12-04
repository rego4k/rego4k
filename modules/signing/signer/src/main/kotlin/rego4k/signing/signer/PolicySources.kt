package rego4k.signing.signer

import rego4k.bundles.Bundle
import rego4k.bundles.files.Manifest
import rego4k.signing.verifier.inclusions.PolicySource

/** The source of the policy of this bundle: the text of each `.rego` file and of the `.manifest`, by path. */
fun Bundle.policySource(): PolicySource =
    PolicySource(modules.map { (name, file) -> name.value to file.source }.toMap() + listOfNotNull(manifest?.let { Manifest.FILE_NAME to it.text }))

/**
 * The bundle of this source: its `.rego` files and its `.manifest`, with no data files. `Decision.reproduce` compiles it
 * if the decision includes the policy source and the caller gives no bundle.
 */
fun PolicySource.bundle(): Bundle = Bundle.of(files.map { (path, text) -> path to text.toByteArray() })
