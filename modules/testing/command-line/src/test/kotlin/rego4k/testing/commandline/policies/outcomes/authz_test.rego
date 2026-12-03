package authz_test

import data.authz

test_alice_allowed if {
	authz.allow with input as {"user": "alice"}
}

test_bob_denied if {
	authz.allow with input as {"user": "bob"}
}

test_undefined if {
	input.nothing
}

test_false := false

test_true := true

test_number := 7

test_string := "yes"
