package rego4k.bundles.errors

/** A bundle is not valid, or it uses a feature that rego4k does not support. */
class BundleException(message: String) : RuntimeException(message)
