package cases_test

test_concat[tc.note] if {
	some tc in [
		{"note": "empty", "a": [], "b": [], "exp": []},
		{"note": "one", "a": [1], "b": [2], "exp": [1, 2]},
		{"note": "wrong", "a": [1], "b": [2], "exp": [2, 1]},
	]
	act := array.concat(tc.a, tc.b)
	act == tc.exp
}

test_nested[x][y] if {
	some x in ["a", "b"]
	some y in [1, 2]
	print("case", x, y)
	[x, y] != ["b", 2]
}

test_obj[k] := v if {
	some k, v in {"p": true, "q": false, "r": 1, "s": null}
}

test_all_fail[n] if {
	some n in [1, 2]
	n > 5
}

test_none[n] if {
	some n in []
}

test_numbers[n] if {
	some n in [1, 2, 3]
	n != 2
}

test_manual[x] if {
	some x in ["m", "n"]
	internal.test_case([x])
	x == "m"
}

todo_test_cases[x] if {
	some x in [1]
}
