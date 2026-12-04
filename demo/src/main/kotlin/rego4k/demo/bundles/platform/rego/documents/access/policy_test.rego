package documents.access_test

import data.documents.access

document := {"id": "roadmap", "classification": " Confidential ", "teams": ["product"], "shares": [{"user": "erin", "expires": "2026-12-31T00:00:00Z"}]}

test_a_member_of_the_team_edits_the_document if {
	access.allow with input as {"action": "edit", "document": document, "user": {"name": "bob", "roles": [], "teams": ["product"]}, "time": "2026-12-04T10:00:00Z"}
}

test_a_share_expires if {
	access.allow with input as {"action": "read", "document": document, "user": {"name": "erin", "roles": [], "teams": []}, "time": "2026-12-04T10:00:00Z"}
	not access.allow with input as {"action": "read", "document": document, "user": {"name": "erin", "roles": [], "teams": []}, "time": "2027-01-04T10:00:00Z"}
}

test_a_contractor_cannot_read_an_internal_document if {
	not access.allow with input as {"action": "read", "document": {"id": "handbook", "classification": "internal", "teams": [], "shares": []}, "user": {"name": "frank", "roles": ["contractor"], "teams": []}, "time": "2026-12-04T10:00:00Z"}
}

test_the_classification_is_in_lower_case if {
	access.classification == "confidential" with input as {"document": document}
}
