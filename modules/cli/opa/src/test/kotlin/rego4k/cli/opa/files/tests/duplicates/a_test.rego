package dup_test

test_dup if {
	true
}

test_dup if {
	false
}

test_dup if {
	input.x == 1
}

default test_default := false

test_default if {
	input.x == 1
}

test_multi if {
	false
} {
	true
}
