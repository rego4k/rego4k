package rego4k.decisions

/** A [decision], and the [envelope] that signs it: the JSON text of a DSSE envelope. See [DecisionSigner]. */
class SignedDecision(val decision: Decision, val envelope: String)
