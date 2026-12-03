package rego4k.signing.verifier.errors

/**
 * A signed decision is not valid, the verifier cannot reproduce it, or a pure signer does not sign it.
 * [cause] is the error that found the problem, if there is one.
 */
class DecisionException(override val message: String, cause: Throwable? = null) : RuntimeException(message, cause)
