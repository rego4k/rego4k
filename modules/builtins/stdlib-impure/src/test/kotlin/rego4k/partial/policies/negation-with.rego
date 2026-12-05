# A `not` with a `with` modifier on an unknown value keeps the vars of its rule, with the number of the rule.
# query: data.example.r
# unknowns: input.xs
# data: {"d": 1}
package example

r := "a" if {
	x := input
	not is_null(x) with data.d as x
}
