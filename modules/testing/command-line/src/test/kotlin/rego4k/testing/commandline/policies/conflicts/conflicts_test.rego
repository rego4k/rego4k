package conflicts_test

test_conflict := x if {
	some x in [1, 2]
}

f(x) := 1

f(x) := 2

test_function_conflict if {
	f(1) == 1
}
