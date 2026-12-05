# If a body is only `true`, OPA's compiler replaces the `true` with the expressions that move the terms of the head.
# query: x := {input.a | true}; y := data.example.r; z := data.example.s
# unknowns: input
package example

r := {input.b | true; 1 > 0}

s := {input.c | true}
