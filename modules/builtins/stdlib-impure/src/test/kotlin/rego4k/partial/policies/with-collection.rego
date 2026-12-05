# A unification with a ground array binds the vars of the other side, also in a support rule with `with` modifiers.
# query: x := data.example.r with input as 1
# unknowns: input.a
package example

r contains 3 if {
	["p"] = [_] with input.a.b as [input, null] with input as "p"
}
