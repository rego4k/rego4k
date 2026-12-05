package rego4k.signing.signer.policies

import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.bundles.Bundle
import rego4k.bundles.files.Manifest
import rego4k.signing.verifier.inclusions.PolicySource

/** The source of the policy of this bundle: the text of each `.rego` file and of the `.manifest`, by path. */
fun Bundle.policySource(): PolicySource =
    PolicySource(modules.map { (name, file) -> name.value to file.source }.toMap() + listOfNotNull(manifest?.let { Manifest.FILE_NAME to it.text }))

/**
 * The bundle of this source: its `.rego` files and its `.manifest`, with no data files. `Decision.reproduce` compiles it
 * if the decision includes the policy source and the caller gives no bundle. This function does not call `Bundle.of`,
 * because `Bundle.of` rejects a manifest that names a wasm module if the module is missing, and a source has none.
 */
fun PolicySource.bundle(): Bundle = Bundle(
    modules = (files - Manifest.FILE_NAME).map { (path, text) -> RegoFileName(path) to RegoFile(text) }.toMap(),
    manifest = files[Manifest.FILE_NAME]?.let(::Manifest),
)
