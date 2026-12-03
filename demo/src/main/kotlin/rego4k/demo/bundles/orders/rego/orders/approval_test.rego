package orders.approval_test

import data.orders.approval

test_a_buyer_within_the_limit if {
	approval.decision.allow with input as {"order": {"amount": 100}, "user": {"department": "sales", "roles": ["buyer"]}}
}

test_an_order_over_the_limit if {
	not approval.decision.allow with input as {"order": {"amount": 3000}, "user": {"department": "sales", "roles": ["buyer"]}}
}

test_a_user_who_is_not_a_buyer if {
	approval.decision.reasons == {"the user is not a buyer"} with input as {"order": {"amount": 10}, "user": {"department": "sales", "roles": []}}
}
