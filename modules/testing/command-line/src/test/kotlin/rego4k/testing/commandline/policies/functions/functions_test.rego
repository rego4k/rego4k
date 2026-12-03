package functions_test

test_func(x) if {
	x == 1
}

double(x) := x * 2

test_double if {
	double(2) == 4
}

test_double_mocked if {
	double(2) == 5 with double as mock_double
}

mock_double(x) := x * 2 + 1
