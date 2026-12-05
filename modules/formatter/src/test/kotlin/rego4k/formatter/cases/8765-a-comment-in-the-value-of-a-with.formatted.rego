package p

test_works if {
	r with opa.runtime as {"env": {"E": "PROD"}}
}

test_comment if {
	r with input as {
		# a comment
		"a": 1,
	}
		with opa.runtime as {"env": {"E": "PROD"}}
}

r := true
