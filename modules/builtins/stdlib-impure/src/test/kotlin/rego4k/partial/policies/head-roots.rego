# `input` and `data` alone are refs in OPA. Thus they move out of a rule head, a comprehension head and a `with` value.
# query: data.example.r[k] = v; y := {input: 1 | input.b > 1}; z := 1 with input.b as input
# unknowns: input.a
# input: {"a": 1, "b": 2}
package example

r[input] := input
