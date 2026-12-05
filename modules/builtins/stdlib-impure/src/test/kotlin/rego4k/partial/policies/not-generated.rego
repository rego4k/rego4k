# A ref that moves out of a `not` is an expression of OPA's compiler (`generated`).
# query: every y in data.example.s { not startswith(data.example.s[y], "a") }
# unknowns: input
package example

s contains input.a
