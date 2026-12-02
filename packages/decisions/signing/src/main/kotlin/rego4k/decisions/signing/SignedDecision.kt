package rego4k.decisions.signing

import rego4k.decisions.Decision

/** A [decision], and the [envelope] that signs it: the JSON text of a DSSE envelope. See [DecisionSigner]. */
class SignedDecision(val decision: Decision, val envelope: String)
