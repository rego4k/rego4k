package p

test_a if {
	foo(
		1,
		2,
	) with input as {"a": 1}
	every x in [1] {
		x == 1
	} with input.b as 2
}

foo(a, b) := a + b
