package errors_test

test_div if {
	x := 1 / 0
	x > 0
}

test_to_number if {
	to_number("abc") == 1
}

test_not_error if {
	not to_number("abc")
}

test_ok if {
	to_number("1") == 1
}
