package rego4k.bundles.signing.jwt

import rego4k.bundles.errors.BundleException
import rego4k.signing.errors.SigningException

/**
 * Runs [block]. If the JWS code or the keys of `rego4k-signing-utils` throw a [SigningException], this function throws a
 * [BundleException] with the same message. Thus each error of a signed bundle is a [BundleException].
 */
internal inline fun <T> bundleErrors(block: () -> T): T = try {
    block()
} catch (e: SigningException) {
    throw BundleException(e.message.orEmpty(), e)
}
