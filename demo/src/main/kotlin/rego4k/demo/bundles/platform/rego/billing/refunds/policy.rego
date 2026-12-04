# The refunds of the billing system. The support tool sends the user, the order and the refund.
package billing.refunds

import data.lib.audit
import data.lib.calendar
import data.lib.money
import data.lib.roles

# The decision for the support tool, with a record for the audit log.
decision := {
	"allow": allow,
	"reasons": reasons,
	"audit": object.union(audit.record("billing/refunds", input.user, allow), {"request": audit.masked_card(input.refund)}),
}

allow := count(reasons) == 0

reasons contains "only the finance team can refund an order" if {
	not roles.has_role(input.user, "finance")
	not roles.is_admin(input.user)
}

reasons contains msg if {
	not money.accepted_currency(input.refund.currency)
	msg := sprintf("the company does not accept the currency %v", [input.refund.currency])
}

reasons contains "the refund is more than the amount of the order" if input.refund.amount > input.order.amount

reasons contains msg if {
	days := calendar.days_between(input.order.paid_at, input.time)
	days > data.billing.refunds.max_days
	msg := sprintf("the order was paid %v days ago, and the limit is %v days", [days, data.billing.refunds.max_days])
}

reasons contains msg if {
	amount := money.in_euros(input.refund.amount, input.refund.currency, data.billing.refunds.rates)
	not money.within_limit(amount, limit)
	msg := sprintf("the refund of %v EUR is over the limit of %v EUR", [amount, limit])
}

# The limit of a refund in euros. A finance manager has a higher limit.
limit := data.billing.refunds.limits.manager if roles.has_role(input.user, "finance-manager")

else := data.billing.refunds.limits.finance
