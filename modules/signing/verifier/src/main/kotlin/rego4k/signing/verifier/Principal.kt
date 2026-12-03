package rego4k.signing.verifier

/**
 * The security principal of the system that sent the input of a decision: the [subject] that the [issuer] authenticated.
 * A subject has a meaning only for its issuer. For example, two identity providers can each have a user `alice`.
 * Thus a verifier must compare both parts. Examples:
 * - A JWT: the `iss` and the `sub` claims, for example `https://login.example.com` and `alice`.
 * - A TLS client certificate: the subject and the issuer of the certificate, for example `CN=Example CA` and `CN=billing`.
 * - SPIFFE: the trust domain and the SPIFFE ID, for example `spiffe://example.com` and `spiffe://example.com/billing`.
 *
 * In the predicate of a signed decision, it is `{"issuer": "...", "subject": "..."}`.
 */
data class Principal(val issuer: String, val subject: String)
