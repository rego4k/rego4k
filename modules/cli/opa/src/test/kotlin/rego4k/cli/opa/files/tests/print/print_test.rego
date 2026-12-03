package print_test

test_print if {
	print("hello", 1, {"a": [1, 2]}, input.missing)
	print({1, 2, 3}, "x", set(), [])
	true
}

test_print_fail if {
	print("before fail")
	false
}

test_print_twice if {
	some x in [1, 2]
	print("x is", x)
	x == 2
}

test_print_empty_line if {
	print("")
	print("after")
	false
}
