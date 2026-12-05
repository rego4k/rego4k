package rego4k.fuzz.targets

/**
 * A case breaks a property that needs no oracle from OPA, for example "a tampered signed decision never verifies". The
 * [kind] and the [signature] group the findings, the [outcomes] go into the digest of the fuzz gate, and the
 * [reproduction] is the YAML of the case for a person.
 */
class PropertyBreak(
    override val kind: String,
    override val signature: String,
    override val outcomes: String,
    override val reproduction: String,
) : Verdict.Broken
