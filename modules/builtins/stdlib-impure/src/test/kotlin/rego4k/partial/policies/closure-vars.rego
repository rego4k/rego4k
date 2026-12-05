# A var of a closure keeps its name, and an arg of a function is a local of OPA's compiler.
# query: x := [y | data.example.f(input.a, y)]; z := {k: t | some k; t := input.b[k]}; w := data.example.g(1, input.c)
# unknowns: input
package example

f(a) := b if b := a + 1

g(_, a) := a if a > 0
