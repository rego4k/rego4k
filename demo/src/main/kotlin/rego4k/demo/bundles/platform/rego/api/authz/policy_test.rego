package api.authz_test

import data.api.authz

test_a_viewer_reads_a_report if {
	authz.decision.allow with input as {"method": "GET", "path": "/reports/q3", "user": {"name": "alice", "roles": ["viewer"]}}
}

test_a_viewer_cannot_edit_a_report if {
	not authz.allow with input as {"method": "PUT", "path": "/reports/q3", "user": {"name": "alice", "roles": ["viewer"]}}
}

test_each_user_calls_the_health_check if {
	authz.allow with input as {"method": "GET", "path": "/health", "user": {"name": "dave", "roles": []}}
}

test_a_service_gets_a_higher_rate_limit if {
	authz.rate_limit == 600 with input as {"user": {"name": "indexer", "roles": ["service"]}}
	authz.rate_limit == 60 with input as {"user": {"name": "alice", "roles": ["viewer"]}}
}

test_the_audit_record_has_no_token if {
	record := authz.decision.audit with input as {"method": "GET", "path": "/health", "token": "secret", "user": {"name": "dave", "roles": []}}
	not record.request.token
}
