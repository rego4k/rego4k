# A call of `print` with an unknown arg stays, as OPA's call `internal.print`.
# query: print(input.a); input.b == 1
# unknowns: input
package example
