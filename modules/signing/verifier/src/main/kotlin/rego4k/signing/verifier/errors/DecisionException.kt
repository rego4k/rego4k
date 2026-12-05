package rego4k.signing.verifier.errors

/**
 * A signed decision or a signed input is not valid, the verifier cannot reproduce a decision, or a pure signer does
 * not sign it.
 * [cause] is the error that found the problem, if there is one.
 */
class DecisionException @JvmOverloads constructor(override val message: String, cause: Throwable? = null) : RuntimeException(message, cause)
