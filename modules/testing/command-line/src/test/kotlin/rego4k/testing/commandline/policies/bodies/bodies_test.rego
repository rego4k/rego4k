package bodies_test

test_every if {
	every x in [1, 2, 3] {
		x > 0
	}
}

test_every_fails if {
	every x in [1, 2, 3] {
		x > 1
	}
}

test_comprehension if {
	{x | some x in [1, 2, 2]} == {1, 2}
}

test_not_fails if {
	not 1 == 1
}

f(x) := y if {
	y := x + 1
	y > 2
}

test_function_fails if {
	f(1) == 2
}
