# The builtin internal.test_case gives a TestCase event with no location. The test runner injects its calls.
# query: data.app.test_sums
package app

test_sums[tc.note] if {
	some tc in [{"note": "one", "a": 1, "sum": 1}, {"note": "two", "a": 1, "sum": 3}]
	internal.test_case([tc.note])
	tc.a + 1 == tc.sum
}
