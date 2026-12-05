package rego4k.bundles.errors

/** A bundle is not valid, or it uses a feature that rego4k does not support. [cause] is the error that found the problem, if there is one. */
class BundleException @JvmOverloads constructor(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
