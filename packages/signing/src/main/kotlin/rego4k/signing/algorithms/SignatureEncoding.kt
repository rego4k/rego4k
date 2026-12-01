package rego4k.signing.algorithms

/**
 * The form of the bytes of an ECDSA signature. The other algorithms have one form only, so the encoding does not change them.
 * - [JWS]: `r` and `s` as two unsigned numbers of fixed length, one after the other (RFC 7518). OPA's bundle signatures use it.
 * - [DER]: a DER SEQUENCE of the INTEGERs `r` and `s` (RFC 3279). cosign and the other DSSE tools use it.
 */
enum class SignatureEncoding { JWS, DER }
