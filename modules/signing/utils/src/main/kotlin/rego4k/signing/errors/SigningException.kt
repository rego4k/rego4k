package rego4k.signing.errors

/** A key, a token or a signature is not valid. [cause] is the error that found the problem, if there is one. */
class SigningException @JvmOverloads constructor(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
