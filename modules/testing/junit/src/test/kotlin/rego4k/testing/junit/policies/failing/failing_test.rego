package failing_test

test_fails if {
	print("checked")
	1 == 2
}

test_error := x if {
	some x in [1, 2]
}

test_cases[n] if {
	some n in ["one", "two"]
	n == "one"
}

todo_test_later if false
