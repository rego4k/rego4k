# The access to the documents of the document store. The store sends the user, the action and the document.
package documents.access

import data.lib.calendar
import data.lib.roles
import data.lib.text

# The decision for the document store.
decision := {"allow": allow, "classification": classification}

# The classification of the document, as the store writes it, in lower case.
classification := text.normalized(input.document.classification)

default allow := false

# A member of the company can read a public or an internal document. A contractor can read only a public document.
allow if {
	input.action == "read"
	classification in readable_classifications
}

# A member of a team of the document can read and edit it.
allow if roles.member_of_any(input.user, input.document.teams)

# A user with a share of the document can read it until the share expires.
allow if {
	input.action == "read"
	some share in input.document.shares
	share.user == input.user.name
	calendar.before(input.time, share.expires)
}

# The legal team can read each document on legal hold.
allow if {
	input.action == "read"
	input.document.id in data.documents.access.legal_hold
	roles.member_of(input.user, "legal")
}

# The classifications that the user can read without a team or a share.
readable_classifications := {"public"} if roles.is_contractor(input.user)

else := {"public", "internal"}
