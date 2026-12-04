package billing.refunds_test

import data.billing.refunds

finance := {"name": "heidi", "roles": ["finance"]}

order := {"amount": 300, "paid_at": "2026-11-20T09:00:00Z"}

test_finance_refunds_a_recent_order if {
	refunds.allow with input as {"user": finance, "order": order, "refund": {"amount": 120, "currency": "GBP", "card_number": "4111111111111111"}, "time": "2026-12-04T10:00:00Z"}
}

test_the_audit_record_masks_the_card_number if {
	record := refunds.decision.audit with input as {"user": finance, "order": order, "refund": {"amount": 120, "currency": "GBP", "card_number": "4111111111111111"}, "time": "2026-12-04T10:00:00Z"}
	record.request.card_number == "4111****"
}

test_a_refund_over_the_limit if {
	refunds.reasons == {"the refund of 600 EUR is over the limit of 500 EUR"} with input as {"user": finance, "order": {"amount": 1000, "paid_at": "2026-11-20T09:00:00Z"}, "refund": {"amount": 600, "currency": "EUR", "card_number": "4111111111111111"}, "time": "2026-12-04T10:00:00Z"}
}

test_an_old_order if {
	not refunds.allow with input as {"user": finance, "order": {"amount": 300, "paid_at": "2026-01-10T09:00:00Z"}, "refund": {"amount": 10, "currency": "EUR", "card_number": "4111111111111111"}, "time": "2026-12-04T10:00:00Z"}
}
