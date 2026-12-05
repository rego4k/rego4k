# A template string is OPA's call `internal.template_string`, with an output var also in a `not`.
# query: x := $"a{input.a}"; not startswith($"{input.b}", "q")
# unknowns: input
package example
