package deployments.approval_test

import data.deployments.approval

payments := {"name": "grace", "roles": [], "teams": ["payments"]}

test_the_owner_deploys_on_a_weekday_morning if {
	approval.decision.allow with input as {"user": payments, "service": "checkout", "environment": "production", "time": "2026-12-03T10:00:00Z"}
}

test_a_deployment_in_the_freeze if {
	approval.deny == {"the deployments to production are frozen: the end of the year"} with input as {"user": payments, "service": "checkout", "environment": "production", "time": "2026-12-22T10:00:00Z"}
}

test_a_tier_1_service_in_the_evening if {
	not approval.decision.allow with input as {"user": payments, "service": "checkout", "environment": "production", "time": "2026-12-03T18:00:00Z"}
}

test_another_team if {
	not approval.decision.allow with input as {"user": payments, "service": "search", "environment": "staging", "time": "2026-12-03T10:00:00Z"}
}
