# The records of the decisions for the audit log.
package lib.audit

import data.lib.text

# The record of a decision. It keeps the name of the user, not the token.
record(decision_point, user, allowed) := {
	"decision_point": decision_point,
	"user": user.name,
	"allowed": allowed,
}

# The fields of a request that the audit log must not keep.
secret_fields := {"token", "password", "card_number"}

# The request without its secret fields.
redacted(request) := object.remove(request, secret_fields)

# The request with the card number masked, for the log of a payment.
masked_card(request) := object.union(redacted(request), {"card_number": text.masked(request.card_number)})
