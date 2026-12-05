# OPA's partial evaluation changes `a == b` to `a = b` in a query and in a `not` of a rule.
# query: not input.a == 1; data.example.allow
# unknowns: input
package example

allow if not input.b == 2
