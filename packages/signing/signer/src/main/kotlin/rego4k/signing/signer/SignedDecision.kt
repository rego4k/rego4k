package rego4k.signing.signer

import rego4k.signing.verifier.Decision

/** A [decision], and the [envelope] that signs it: the JSON text of a DSSE envelope. See [DecisionSigner]. */
class SignedDecision(val decision: Decision, val envelope: String)
