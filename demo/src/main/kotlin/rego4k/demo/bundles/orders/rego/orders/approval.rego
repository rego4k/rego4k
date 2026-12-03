package orders.approval

import data.lib.money
import data.lib.roles

# The decision: allow the order if no reason refuses it.
decision := {"allow": count(reasons) == 0, "reasons": reasons}

reasons contains "the user is not a buyer" if not roles.is_buyer(input.user)

reasons contains msg if {
	not money.within_limit(input.order.amount, data.orders.limits[input.user.department])
	msg := sprintf("the amount %v is over the limit of the department %v", [input.order.amount, input.user.department])
}

# An auditor can read each order. The purchasing system asks for this decision on another path.
can_read if roles.is_auditor(input.user)

can_read if roles.is_admin(input.user)
