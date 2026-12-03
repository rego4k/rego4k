package app.policy_test

import data.app.policy.deny as denials

test_eve_denied if {
	"eve is denied" in denials with input as {"user": "eve"}
}

test_bob_denied if {
	count(denials) > 0 with input as {"user": "bob"}
}
