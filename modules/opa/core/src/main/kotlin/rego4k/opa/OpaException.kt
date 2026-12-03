package rego4k.opa

/** OPA failed, or rego4k could not start it. If OPA wrote an error, the message holds it. */
class OpaException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
